package app.kindesk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Scheduled meetings and meeting history, kept on this device.
 *
 * Used by both the Android app and the Windows app (plain Java, no Android classes).
 * If the person signs in, {@link Account} locks this data with a key made from their
 * password before sending it to the Kindesk server, so the server cannot read it.
 */
final class Planner {

    static final int REPEAT_NONE = 0;
    static final int REPEAT_DAILY = 1;
    static final int REPEAT_WEEKDAYS = 2;
    static final int REPEAT_WEEKLY = 3;
    static final String[] REPEAT_NAMES = {"Does not repeat", "Every day", "Every weekday (Mon–Fri)", "Every week"};

    static final int MAX_HISTORY = 500;
    static final int MAX_ATTENDEES = 300;
    private static final int FORMAT = 3; // 2 adds meeting notes; 3 adds the remote-help log
    private static final SecureRandom RANDOM = new SecureRandom();

    /** A meeting planned for later. The code stays the same, so the link can be sent in advance. */
    static final class Meeting {
        String id;
        String title = "";
        long start;            // first start, ms since 1970
        int minutes = 30;
        String code;
        int repeat;
        String note = "";
        boolean remind = true; // reminder 10 minutes before
        long updated;
        boolean deleted;

        Meeting copy() {
            Meeting m = new Meeting();
            m.id = id;
            m.title = title;
            m.start = start;
            m.minutes = minutes;
            m.code = code;
            m.repeat = repeat;
            m.note = note;
            m.remind = remind;
            m.updated = updated;
            m.deleted = deleted;
            return m;
        }
    }

    /** One person seen in a meeting: name, first seen, last seen. */
    static final class Attendee {
        String name;
        long first;
        long last;

        Attendee(String name, long first, long last) {
            this.name = name;
            this.first = first;
            this.last = last;
        }

        long minutes() {
            return Math.max(0, (last - first) / 60_000L);
        }
    }

    /** One meeting this person took part in. */
    static final class Visit {
        String id;
        String code = "";
        String title = "";
        long joined;
        long left;
        boolean host;
        int peak;
        int chats;
        int hands;
        int polls;
        boolean recorded;
        /** Meeting notes with their summary, made on this device ("" when none were taken). */
        String notes = "";
        /** Remote help log: who was allowed to control this device, and when (kept on this device). */
        String events = "";
        final List<Attendee> attendees = new ArrayList<>();
        long updated;
        boolean deleted;

        long minutes() {
            long end = left > 0 ? left : System.currentTimeMillis();
            return Math.max(0, (end - joined) / 60_000L);
        }
    }

    final List<Meeting> meetings = new ArrayList<>();
    final List<Visit> history = new ArrayList<>();

    // ------------------------------------------------------------------ shared copy on this device

    private static Planner shared;
    private static File sharedFile;

    /** The one planner of this device, loaded from (and saved to) a file in the given folder. */
    static synchronized Planner open(File folder) {
        if (shared == null) {
            folder.mkdirs();
            sharedFile = new File(folder, "kindesk-planner.dat");
            Planner p = null;
            try {
                if (sharedFile.exists()) p = fromBytes(Files.readAllBytes(sharedFile.toPath()));
            } catch (IOException e) {
                p = null; // damaged file: start again rather than crash
            }
            shared = p != null ? p : new Planner();
        }
        return shared;
    }

    /** Writes the shared planner to its file (safely: a half-written file is never left behind). */
    static void saveShared() {
        Planner p;
        File f;
        synchronized (Planner.class) {
            p = shared;
            f = sharedFile;
        }
        if (p == null || f == null) return;
        try {
            byte[] data;
            synchronized (p) {
                data = p.toBytes();
            }
            File tmp = new File(f.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(data);
                out.getFD().sync();
            }
            try {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
            // Could not save; the data stays in memory.
        }
    }

    /** For tests. */
    static synchronized void resetShared() {
        shared = null;
        sharedFile = null;
    }

    static String newId() {
        byte[] b = new byte[9];
        RANDOM.nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
        return sb.toString();
    }

    // ------------------------------------------------------------------ scheduled meetings

    synchronized Meeting schedule(String title, long start, int minutes, int repeat, String note) {
        Meeting m = new Meeting();
        m.id = newId();
        m.title = clean(title, 80, "Meeting");
        m.start = start;
        m.minutes = Math.max(5, Math.min(24 * 60, minutes));
        m.code = SecureChannel.newCode();
        m.repeat = Math.max(0, Math.min(3, repeat));
        m.note = clean(note, 500, "");
        m.updated = System.currentTimeMillis();
        meetings.add(m);
        return m;
    }

    synchronized void update(Meeting m) {
        m.title = clean(m.title, 80, "Meeting");
        m.note = clean(m.note, 500, "");
        m.updated = System.currentTimeMillis();
    }

    /** Deleting keeps a small marker so other signed-in devices delete it too. */
    synchronized void delete(Meeting m) {
        m.deleted = true;
        m.title = "";
        m.note = "";
        m.updated = System.currentTimeMillis();
    }

    synchronized Meeting meeting(String id) {
        for (Meeting m : meetings) {
            if (m.id.equals(id) && !m.deleted) return m;
        }
        return null;
    }

    synchronized Meeting meetingWithCode(String code) {
        if (code == null) return null;
        for (Meeting m : meetings) {
            if (!m.deleted && code.equalsIgnoreCase(m.code)) return m;
        }
        return null;
    }

    /** The start of the next time this meeting happens that has not ended yet, or -1 if none. */
    static long nextStart(Meeting m, long now) {
        long length = m.minutes * 60_000L;
        if (m.repeat == REPEAT_NONE) return m.start + length > now ? m.start : -1;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(m.start);
        for (int i = 0; i < 4000; i++) {
            long t = c.getTimeInMillis();
            int dow = c.get(Calendar.DAY_OF_WEEK);
            boolean ok = m.repeat != REPEAT_WEEKDAYS || (dow != Calendar.SATURDAY && dow != Calendar.SUNDAY);
            if (ok && t + length > now) return t;
            c.add(Calendar.DAY_OF_MONTH, m.repeat == REPEAT_WEEKLY ? 7 : 1);
        }
        return -1;
    }

    /** Upcoming meetings, soonest first, each with the time it next starts. */
    synchronized List<Object[]> upcoming(long now) {
        List<Object[]> out = new ArrayList<>();
        for (Meeting m : meetings) {
            if (m.deleted) continue;
            long t = nextStart(m, now);
            if (t >= 0) out.add(new Object[]{m, t});
        }
        Collections.sort(out, (a, b) -> Long.compare((Long) a[1], (Long) b[1]));
        return out;
    }

    /** Meetings that are over and do not repeat (shown as "past"). */
    synchronized List<Meeting> past(long now) {
        List<Meeting> out = new ArrayList<>();
        for (Meeting m : meetings) {
            if (!m.deleted && nextStart(m, now) < 0) out.add(m);
        }
        Collections.sort(out, (a, b) -> Long.compare(b.start, a.start));
        return out;
    }

    /** Reminders due between two times: meetings starting 10 minutes after a moment in (from, to]. */
    synchronized List<Object[]> remindersDue(long from, long to) {
        List<Object[]> out = new ArrayList<>();
        for (Meeting m : meetings) {
            if (m.deleted || !m.remind) continue;
            long t = nextStart(m, from + 10 * 60_000L - 1);
            if (t < 0) continue;
            long remindAt = t - 10 * 60_000L;
            if (remindAt > from && remindAt <= to) out.add(new Object[]{m, t});
        }
        return out;
    }

    /** The soonest moment a reminder should go off, or -1. */
    synchronized long nextReminder(long now) {
        long best = -1;
        for (Meeting m : meetings) {
            if (m.deleted || !m.remind) continue;
            long t = nextStart(m, now + 10 * 60_000L);
            if (t < 0) continue;
            long at = t - 10 * 60_000L;
            if (best < 0 || at < best) best = at;
        }
        return best;
    }

    static String inviteText(String server, Meeting m, long start) {
        StringBuilder sb = new StringBuilder();
        sb.append("Kindesk meeting: ").append(m.title).append('\n');
        sb.append("When: ").append(when(start)).append(" (").append(m.minutes).append(" min)");
        if (m.repeat != REPEAT_NONE) sb.append(", ").append(REPEAT_NAMES[m.repeat].toLowerCase(Locale.ROOT));
        sb.append('\n');
        if (!m.note.isEmpty()) sb.append(m.note).append('\n');
        sb.append('\n').append(Room.inviteText(server, m.code));
        return sb.toString();
    }

    // ------------------------------------------------------------------ meeting history

    /** Starts recording that this person is in a meeting. Returns the visit to update. */
    synchronized Visit startVisit(String code, boolean host) {
        Visit v = new Visit();
        v.id = newId();
        v.code = code == null ? "" : code;
        Meeting planned = meetingWithCode(code);
        v.title = planned != null ? planned.title : (host ? "My meeting" : "Meeting");
        v.joined = System.currentTimeMillis();
        v.host = host;
        v.updated = v.joined;
        history.add(v);
        trimHistory();
        return v;
    }

    /** Called with the names of everyone currently in the meeting. */
    synchronized void seen(Visit v, List<String> names) {
        if (v == null) return;
        long now = System.currentTimeMillis();
        v.peak = Math.max(v.peak, names.size());
        Map<String, Attendee> byName = new HashMap<>();
        for (Attendee a : v.attendees) byName.put(a.name, a);
        for (String n : names) {
            String name = clean(n, 40, "Guest");
            Attendee a = byName.get(name);
            if (a == null) {
                if (v.attendees.size() >= MAX_ATTENDEES) continue;
                a = new Attendee(name, now, now);
                v.attendees.add(a);
                byName.put(name, a);
            } else {
                a.last = now;
            }
        }
        v.updated = now;
    }

    synchronized void endVisit(Visit v, List<String> names) {
        if (v == null || v.left > 0) return;
        seen(v, names);
        v.left = System.currentTimeMillis();
        v.updated = v.left;
    }

    synchronized void deleteVisit(Visit v) {
        v.deleted = true;
        v.attendees.clear();
        v.notes = "";
        v.title = "";
        v.updated = System.currentTimeMillis();
    }

    synchronized void clearHistory() {
        for (Visit v : history) {
            if (!v.deleted) deleteVisit(v);
        }
    }

    synchronized List<Visit> visits() {
        List<Visit> out = new ArrayList<>();
        for (Visit v : history) {
            if (!v.deleted) out.add(v);
        }
        Collections.sort(out, (a, b) -> Long.compare(b.joined, a.joined));
        return out;
    }

    private void trimHistory() {
        if (history.size() <= MAX_HISTORY) return;
        Collections.sort(history, (a, b) -> Long.compare(a.joined, b.joined));
        while (history.size() > MAX_HISTORY) history.remove(0);
    }

    // ------------------------------------------------------------------ reports

    /** A short summary of the last {@code days} days. */
    synchronized String summary(int days, long now) {
        long since = now - days * 24L * 3600_000L;
        int count = 0;
        int hosted = 0;
        long minutes = 0;
        long peopleTotal = 0;
        int chats = 0;
        Map<String, Integer> titles = new LinkedHashMap<>();
        for (Visit v : history) {
            if (v.deleted || v.joined < since) continue;
            count++;
            if (v.host) hosted++;
            minutes += v.minutes();
            peopleTotal += v.peak;
            chats += v.chats;
            Integer n = titles.get(v.title);
            titles.put(v.title, n == null ? 1 : n + 1);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Last ").append(days).append(" days\n");
        sb.append("Meetings: ").append(count).append(" (you hosted ").append(hosted).append(")\n");
        sb.append("Time in meetings: ").append(duration(minutes)).append('\n');
        if (count > 0) {
            sb.append("Average length: ").append(duration(minutes / count)).append('\n');
            sb.append("Average people: ").append(Math.round(peopleTotal / (double) count)).append('\n');
            sb.append("Chat messages: ").append(chats).append('\n');
            String top = null;
            int topN = 0;
            for (Map.Entry<String, Integer> e : titles.entrySet()) {
                if (e.getValue() > topN) {
                    top = e.getKey();
                    topN = e.getValue();
                }
            }
            if (top != null && topN > 1) sb.append("Most frequent: ").append(top).append(" (").append(topN).append("×)\n");
        }
        int upcoming = upcoming(now).size();
        sb.append("Scheduled ahead: ").append(upcoming);
        return sb.toString();
    }

    /** The attendance report of one meeting. */
    static String report(Visit v) {
        StringBuilder sb = new StringBuilder();
        sb.append(v.title).append('\n');
        sb.append(when(v.joined)).append(" · ").append(duration(v.minutes()));
        sb.append(v.host ? " · you hosted\n" : " · you joined\n");
        sb.append("Code: ").append(v.code).append('\n');
        sb.append("Most people at once: ").append(v.peak).append('\n');
        sb.append("Chat messages: ").append(v.chats).append(" · Hands raised: ").append(v.hands)
                .append(" · Polls: ").append(v.polls).append(v.recorded ? " · Recorded\n" : "\n");
        if (!v.notes.isEmpty()) sb.append("Meeting notes: yes (see below)\n");
        sb.append("\nAttendance (").append(v.attendees.size()).append(" people)\n");
        SimpleDateFormat t = new SimpleDateFormat("HH:mm", Locale.getDefault());
        for (Attendee a : v.attendees) {
            sb.append("• ").append(a.name).append("  ").append(t.format(new Date(a.first))).append("–")
                    .append(t.format(new Date(a.last))).append("  (").append(duration(a.minutes())).append(")\n");
        }
        if (!v.events.isEmpty()) sb.append("\nRemote help log\n").append(v.events);
        if (!v.notes.isEmpty()) sb.append('\n').append(v.notes);
        return sb.toString();
    }

    /** All history as a spreadsheet file (CSV), one row per person per meeting. */
    synchronized String csv() {
        StringBuilder sb = new StringBuilder("Meeting,Date,Start,End,Minutes,Role,Code,Most people,Chats,Person,"
                + "First seen,Last seen,Person minutes\r\n");
        SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        SimpleDateFormat t = new SimpleDateFormat("HH:mm", Locale.ROOT);
        for (Visit v : visits()) {
            String base = cell(v.title) + "," + d.format(new Date(v.joined)) + "," + t.format(new Date(v.joined))
                    + "," + (v.left > 0 ? t.format(new Date(v.left)) : "") + "," + v.minutes() + ","
                    + (v.host ? "Host" : "Participant") + "," + v.code + "," + v.peak + "," + v.chats + ",";
            if (v.attendees.isEmpty()) {
                sb.append(base).append(",,,\r\n");
            }
            for (Attendee a : v.attendees) {
                sb.append(base).append(cell(a.name)).append(',').append(t.format(new Date(a.first))).append(',')
                        .append(t.format(new Date(a.last))).append(',').append(a.minutes()).append("\r\n");
            }
        }
        return sb.toString();
    }

    private static String cell(String s) {
        String x = s == null ? "" : s;
        if (!x.isEmpty() && "=+-@".indexOf(x.charAt(0)) >= 0) x = "'" + x; // stop spreadsheet formulas
        if (x.contains(",") || x.contains("\"") || x.contains("\n")) x = "\"" + x.replace("\"", "\"\"") + "\"";
        return x;
    }

    static String when(long t) {
        return new SimpleDateFormat("EEE d MMM yyyy, h:mm a", Locale.getDefault()).format(new Date(t));
    }

    static String duration(long minutes) {
        if (minutes < 60) return minutes + " min";
        return (minutes / 60) + " h " + (minutes % 60) + " min";
    }

    private static String clean(String s, int max, String fallback) {
        if (s == null) return fallback;
        String t = s.replaceAll("[\\p{Cntrl}&&[^\n]]", " ").trim();
        if (t.length() > max) t = t.substring(0, max);
        return t.isEmpty() ? fallback : t;
    }

    // ------------------------------------------------------------------ joining two copies

    /** Brings in changes from another device's copy: for each item, the newest change wins. */
    synchronized void merge(Planner other) {
        Map<String, Meeting> mine = new HashMap<>();
        for (Meeting m : meetings) mine.put(m.id, m);
        for (Meeting o : other.meetings) {
            Meeting m = mine.get(o.id);
            if (m == null) {
                meetings.add(o.copy());
            } else if (o.updated > m.updated) {
                meetings.set(meetings.indexOf(m), o.copy());
            }
        }
        Map<String, Visit> visits = new HashMap<>();
        for (Visit v : history) visits.put(v.id, v);
        for (Visit o : other.history) {
            Visit v = visits.get(o.id);
            if (v == null) {
                history.add(o);
            } else if (o.updated > v.updated) {
                if (!o.deleted && o.notes.isEmpty()) o.notes = v.notes; // the box may carry fewer notes
                history.set(history.indexOf(v), o);
            }
        }
        trimHistory();
    }

    // ------------------------------------------------------------------ saving

    synchronized byte[] toBytes() throws IOException {
        return toBytes(Integer.MAX_VALUE);
    }

    /**
     * For upload: meeting notes are kept only for the newest {@code keepNotes} meetings, so the
     * locked box stays small. This device keeps all its notes.
     */
    synchronized byte[] toBytes(int keepNotes) throws IOException {
        java.util.Set<Visit> withNotes = new java.util.HashSet<>();
        List<Visit> sorted = new ArrayList<>(history);
        Collections.sort(sorted, (a, b) -> Long.compare(b.joined, a.joined));
        for (Visit v : sorted) {
            if (withNotes.size() >= keepNotes) break;
            if (!v.notes.isEmpty()) withNotes.add(v);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        out.writeInt(FORMAT);
        out.writeInt(meetings.size());
        for (Meeting m : meetings) {
            out.writeUTF(m.id);
            out.writeUTF(m.title);
            out.writeLong(m.start);
            out.writeInt(m.minutes);
            out.writeUTF(m.code == null ? "" : m.code);
            out.writeByte(m.repeat);
            out.writeUTF(m.note);
            out.writeBoolean(m.remind);
            out.writeLong(m.updated);
            out.writeBoolean(m.deleted);
        }
        out.writeInt(history.size());
        for (Visit v : history) {
            out.writeUTF(v.id);
            out.writeUTF(v.code);
            out.writeUTF(v.title);
            out.writeLong(v.joined);
            out.writeLong(v.left);
            out.writeBoolean(v.host);
            out.writeInt(v.peak);
            out.writeInt(v.chats);
            out.writeInt(v.hands);
            out.writeInt(v.polls);
            out.writeBoolean(v.recorded);
            out.writeLong(v.updated);
            out.writeBoolean(v.deleted);
            out.writeInt(v.attendees.size());
            for (Attendee a : v.attendees) {
                out.writeUTF(a.name);
                out.writeLong(a.first);
                out.writeLong(a.last);
            }
            writeLong(out, withNotes.contains(v) ? v.notes : "");
            writeLong(out, v.events);
        }
        out.flush();
        return bos.toByteArray();
    }

    /** writeUTF is limited to 64 KB; notes can be longer. */
    private static void writeLong(DataOutputStream out, String s) throws IOException {
        byte[] b = (s == null ? "" : s).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        out.writeInt(b.length);
        out.write(b);
    }

    private static String readLong(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > 4_000_000) throw new IOException("bad data");
        byte[] b = new byte[n];
        in.readFully(b);
        return new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }

    static Planner fromBytes(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int format = in.readInt();
        if (format < 1 || format > FORMAT) throw new IOException("Unknown planner format");
        Planner p = new Planner();
        int n = in.readInt();
        if (n < 0 || n > 100_000) throw new IOException("bad data");
        for (int i = 0; i < n; i++) {
            Meeting m = new Meeting();
            m.id = in.readUTF();
            m.title = in.readUTF();
            m.start = in.readLong();
            m.minutes = in.readInt();
            m.code = in.readUTF();
            m.repeat = in.readByte();
            m.note = in.readUTF();
            m.remind = in.readBoolean();
            m.updated = in.readLong();
            m.deleted = in.readBoolean();
            p.meetings.add(m);
        }
        n = in.readInt();
        if (n < 0 || n > 100_000) throw new IOException("bad data");
        for (int i = 0; i < n; i++) {
            Visit v = new Visit();
            v.id = in.readUTF();
            v.code = in.readUTF();
            v.title = in.readUTF();
            v.joined = in.readLong();
            v.left = in.readLong();
            v.host = in.readBoolean();
            v.peak = in.readInt();
            v.chats = in.readInt();
            v.hands = in.readInt();
            v.polls = in.readInt();
            v.recorded = in.readBoolean();
            v.updated = in.readLong();
            v.deleted = in.readBoolean();
            int a = in.readInt();
            if (a < 0 || a > 10_000) throw new IOException("bad data");
            for (int j = 0; j < a; j++) v.attendees.add(new Attendee(in.readUTF(), in.readLong(), in.readLong()));
            if (format >= 2) v.notes = readLong(in);
            if (format >= 3) v.events = readLong(in);
            p.history.add(v);
        }
        return p;
    }
}
