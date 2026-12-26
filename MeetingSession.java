package app.kindesk;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The phone's place in a Kindesk meeting. Lives as long as the meeting, even if the
 * meeting screen is closed, so screen sharing and voice keep working in the background.
 */
final class MeetingSession implements RoomClient.Listener {

    /** What the meeting screen wants to hear about. Called on background threads. */
    interface Ui {
        void refresh();

        void onScreen(int personId);

        void toast(String text);

        void closed(String reason);

        /** New chat message, reaction, poll, whiteboard stroke or waiting-room change. */
        default void extrasChanged(String toastText) {
        }

        /** Captions changed (show or hide the caption line). */
        default void captionsChanged() {
        }

        /** Someone asks to control this phone: show the Allow / Don't allow question. */
        default void askAllowControl(int fromId, String name) {
        }

        /** Control was asked for, but the Kindesk Accessibility switch is off: explain how to turn it on. */
        default void needControlSetup(String name) {
        }

        /** Phone Doctor: a health report arrived from this phone. */
        default void doctorReady(int fromId) {
        }

        /** Someone asks to control this phone but it is not sharing yet: offer "Share and allow". */
        default void askShareAndAllow(int fromId, String name) {
        }

        /** A drawing or "tap here" arrived (redraw the pointer layer). */
        default void marksChanged() {
        }

        /** A whole file arrived and is ready to open or save. */
        default void fileArrived(Incoming f) {
        }

        /** The class quiz changed (started, answers counted, results). */
        default void quizChanged() {
        }

        /** Teach mode finished on this phone: offer to save the steps as a guide. */
        default void teachReady(String helper) {
        }
    }

    // ------------------------------------------------------------------ pointer: draw and "tap here" on a shared screen

    static final class Mark {
        final int from;
        final int owner;
        final byte kind;
        final int color;
        final float[] pts; // 0..1 across, 0..1 down
        final long at = System.currentTimeMillis();

        Mark(int from, int owner, byte kind, int color, float[] pts) {
            this.from = from;
            this.owner = owner;
            this.kind = kind;
            this.color = color;
            this.pts = pts;
        }
    }

    final List<Mark> marks = java.util.Collections.synchronizedList(new ArrayList<>());

    /** The marks on one person's screen, newest last; old ones are dropped. */
    List<Mark> marksFor(int owner) {
        long now = System.currentTimeMillis();
        List<Mark> out = new ArrayList<>();
        synchronized (marks) {
            marks.removeIf(m -> now - m.at > 6000);
            for (Mark m : marks) if (m.owner == owner) out.add(m);
        }
        return out;
    }

    private long lastDrawCount;

    void sendMark(int owner, byte kind, int color, float[] pts) {
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastDrawCount > 10_000) { // one "draw" per burst, not per line piece
            lastDrawCount = nowMs;
            Usage.count(app, "draw");
        }
        int n = pts == null ? 0 : pts.length / 2;
        short[] s = new short[n * 2];
        for (int i = 0; i < n * 2; i++) s[i] = (short) Math.max(0, Math.min(10000, Math.round(pts[i] * 10000)));
        client.sendPointer(owner, kind, color, s);
        if (kind == Room.PT_CLEAR) {
            synchronized (marks) {
                marks.removeIf(m -> m.owner == owner);
            }
        } else {
            marks.add(new Mark(myId, owner, kind, color, pts));
        }
        Ui u = ui;
        if (u != null) u.marksChanged();
    }

    private boolean toldAboutMarks;

    @Override
    public void onPointer(int fromId, int owner, byte kind, int color, short[] points) {
        if (kind == Room.PT_CLEAR) {
            synchronized (marks) {
                marks.removeIf(m -> m.owner == owner);
            }
        } else {
            float[] f = new float[points.length];
            for (int i = 0; i < f.length; i++) f[i] = points[i] / 10000f;
            marks.add(new Mark(fromId, owner, kind, color, f));
        }
        if (owner == myId && sharing) {
            // On my own phone: show it on top of whatever app is open (needs the Kindesk helper switch).
            RemoteControlService svc = RemoteControlService.instance;
            if (svc != null) {
                svc.showMarks();
            } else if (!toldAboutMarks) {
                toldAboutMarks = true;
                Ui u = ui;
                if (u != null) u.toast(Lang.t("{name} is pointing on your screen. Turn on the Kindesk helper switch "
                        + "to see it on top of your apps.", nameOf(fromId)));
            }
        }
        Ui u = ui;
        if (u != null) u.marksChanged();
    }

    // ------------------------------------------------------------------ file transfer (photos, PDFs)

    static final class Incoming {
        final int from;
        final int id;
        final String name;
        final String mime;
        final long size;
        final java.io.File file;
        long received;
        boolean broken;
        java.io.OutputStream out;

        Incoming(int from, int id, String name, String mime, long size, java.io.File file) {
            this.from = from;
            this.id = id;
            this.name = name;
            this.mime = mime;
            this.size = size;
            this.file = file;
        }
    }

    private final Map<String, Incoming> incoming = new ConcurrentHashMap<>();
    volatile String sendingFile;   // name of the file going out now (null when none)
    volatile int sendingPercent;

    /** Sends a file (up to 25 MB) to one person or everyone (-1). Runs on its own thread. */
    void sendFile(android.net.Uri uri, String name, String mime, long size, int target) {
        if (size <= 0 || size > Room.MAX_FILE || sendingFile != null) return;
        String clean = name == null ? "file" : name.replaceAll("[\\/:*?\"<>|\t\n]", "_");
        if (clean.length() > 120) clean = clean.substring(clean.length() - 120);
        final String fileName = clean;
        sendingFile = fileName;
        sendingPercent = 0;
        Usage.count(app, "file_sent");
        Thread t = new Thread(() -> {
            int id = new java.util.Random().nextInt(Integer.MAX_VALUE);
            boolean ok = false;
            try (java.io.InputStream in = app.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("no file");
                byte[] meta = (fileName + "\t" + (mime == null ? "application/octet-stream" : mime))
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                client.sendFilePart(target, Room.FL_OFFER,
                        java.nio.ByteBuffer.allocate(12 + meta.length).putInt(id).putLong(size).put(meta).array());
                byte[] buf = new byte[Room.FILE_CHUNK];
                long sent = 0;
                while (sent < size) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, size - sent));
                    if (n <= 0) break;
                    while (!client.roomForFile()) Thread.sleep(40); // voice and controls go first
                    client.sendFilePart(target, Room.FL_CHUNK, java.nio.ByteBuffer.allocate(8 + n).putInt(id)
                            .putInt((int) sent).put(buf, 0, n).array());
                    sent += n;
                    sendingPercent = (int) (sent * 100 / size);
                    Thread.sleep(25);
                }
                if (sent == size) {
                    client.sendFilePart(target, Room.FL_DONE, java.nio.ByteBuffer.allocate(4).putInt(id).array());
                    ok = true;
                } else {
                    client.sendFilePart(target, Room.FL_CANCEL, java.nio.ByteBuffer.allocate(4).putInt(id).array());
                }
            } catch (Exception e) {
                client.sendFilePart(target, Room.FL_CANCEL, java.nio.ByteBuffer.allocate(4).putInt(id).array());
            } finally {
                sendingFile = null;
            }
            Ui u = ui;
            if (u != null) u.toast(ok ? Lang.t("Sent: {name}", fileName) : Lang.t("Could not send {name}.", fileName));
        }, "kindesk-file-send");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void onFile(int fromId, int target, byte kind, byte[] body, int off) {
        if (fromId == myId || body.length < off + 4) return;
        int id = java.nio.ByteBuffer.wrap(body, off, 4).getInt();
        String key = fromId + ":" + id;
        try {
            if (kind == Room.FL_OFFER) {
                if (body.length < off + 12 || incoming.size() > 8) return;
                long size = java.nio.ByteBuffer.wrap(body, off + 4, 8).getLong();
                String[] meta = new String(body, off + 12, body.length - off - 12,
                        java.nio.charset.StandardCharsets.UTF_8).split("\t", 2);
                if (size <= 0 || size > Room.MAX_FILE) return;
                String name = meta[0].replaceAll("[\\/:*?\"<>|]", "_");
                if (name.isEmpty() || name.startsWith(".")) name = "file" + name;
                java.io.File dir = new java.io.File(app.getCacheDir(), "kindesk-in");
                dir.mkdirs();
                java.io.File f = new java.io.File(dir, id + "-" + name);
                Incoming in = new Incoming(fromId, id, name, meta.length > 1 ? meta[1] : "", size, f);
                in.out = new java.io.BufferedOutputStream(new java.io.FileOutputStream(f));
                incoming.put(key, in);
                Ui u = ui;
                if (u != null) u.toast(Lang.t("{name} is sending you a file…", nameOf(fromId)));
            } else if (kind == Room.FL_CHUNK) {
                Incoming in = incoming.get(key);
                if (in == null || in.broken || body.length < off + 8) return;
                int at = java.nio.ByteBuffer.wrap(body, off + 4, 4).getInt();
                int n = body.length - off - 8;
                if (at != in.received || in.received + n > in.size) {
                    in.broken = true; // a piece went missing on a weak network
                    return;
                }
                in.out.write(body, off + 8, n);
                in.received += n;
            } else if (kind == Room.FL_DONE || kind == Room.FL_CANCEL) {
                Incoming in = incoming.remove(key);
                if (in == null) return;
                try {
                    in.out.close();
                } catch (IOException ignored) {
                    // Closed.
                }
                Ui u = ui;
                if (kind == Room.FL_DONE && !in.broken && in.received == in.size) {
                    if (u != null) u.fileArrived(in);
                } else {
                    in.file.delete();
                    if (u != null) u.toast(Lang.t("{name}'s file did not arrive fully. Ask them to send it again.",
                            nameOf(fromId)));
                }
            }
        } catch (IOException e) {
            Incoming in = incoming.remove(key);
            if (in != null) in.file.delete();
        }
    }

    // ------------------------------------------------------------------ class quiz

    static final class Quiz {
        int id;
        String question;
        String[] options;
        int seconds;
        long startedAt;
        int myAnswer = -1;
        int answered;           // host and co-hosts: how many answered so far
        int correct = -1;       // after the results
        int[] counts;
        String board = "";      // "name\tpoints\n" top 10
        int myCorrectOption = -1; // host: the right option they chose
    }

    volatile Quiz quiz;

    void startQuiz(String question, List<String> options, int correct, int seconds) {
        StringBuilder t = new StringBuilder(question.replace('\t', ' '));
        for (String o : options) t.append('\t').append(o.replace('\t', ' '));
        byte[] text = t.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int id = new java.util.Random().nextInt(Integer.MAX_VALUE);
        Quiz q = new Quiz();
        q.id = id;
        q.question = question;
        q.options = options.toArray(new String[0]);
        q.seconds = seconds;
        q.startedAt = System.currentTimeMillis();
        q.myCorrectOption = correct;
        quiz = q;
        Usage.count(app, "quiz");
        client.sendQuiz(java.nio.ByteBuffer.allocate(6 + text.length).put(Room.QZ_START).putInt(id)
                .put((byte) seconds).put(text).array());
    }

    void answerQuiz(int option) {
        Quiz q = quiz;
        if (q == null || q.myAnswer >= 0 || q.correct >= 0) return;
        q.myAnswer = option;
        client.sendQuiz(java.nio.ByteBuffer.allocate(6).put(Room.QZ_ANSWER).putInt(q.id).put((byte) option).array());
    }

    void endQuiz() {
        Quiz q = quiz;
        if (q == null || q.myCorrectOption < 0) return;
        client.sendQuiz(java.nio.ByteBuffer.allocate(6).put(Room.QZ_END).putInt(q.id).put((byte) q.myCorrectOption)
                .array());
    }

    @Override
    public void onQuiz(byte[] b) {
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(b);
        byte kind = bb.get();
        int id = bb.getInt();
        Quiz q = quiz;
        if (kind == Room.QZ_START && b.length > 6) {
            int seconds = bb.get() & 0xFF;
            String[] parts = new String(b, 6, b.length - 6, java.nio.charset.StandardCharsets.UTF_8).split("\t", -1);
            if (parts.length < 3) return;
            if (q == null || q.id != id) {
                q = new Quiz();
                q.id = id;
                q.startedAt = System.currentTimeMillis();
            }
            q.question = parts[0];
            q.options = java.util.Arrays.copyOfRange(parts, 1, parts.length);
            q.seconds = seconds;
            quiz = q;
        } else if (kind == Room.QZ_ANSWER && q != null && q.id == id && b.length >= 9) {
            q.answered = bb.getInt();
        } else if (kind == Room.QZ_RESULT && b.length >= 7) {
            if (q == null || q.id != id) return;
            q.correct = bb.get() & 0xFF;
            int n = bb.get() & 0xFF;
            if (b.length < 7 + 4 * n) return;
            q.counts = new int[n];
            for (int i = 0; i < n; i++) q.counts[i] = bb.getInt();
            q.board = new String(b, 7 + 4 * n, b.length - 7 - 4 * n, java.nio.charset.StandardCharsets.UTF_8);
        } else {
            return;
        }
        Ui u = ui;
        if (u != null) u.quizChanged();
    }

    // ------------------------------------------------------------------ Teach mode: each helper tap becomes a guide step

    volatile boolean teaching;
    private String teacher;
    /** Helper's side: phones where I turned Teach mode on. */
    final Set<Integer> teachingOn = ConcurrentHashMap.newKeySet();

    void sendTeach(int phoneId, boolean on) {
        if (on) Usage.count(app, "teach_mode");
        client.sendFleetCommand(phoneId, "teach", on ? "on" : "off");
    }

    private void teachStep(Room.Input in) {
        Bitmap now = screens.get(myId);
        if (now == null || guideShots.size() >= 40) return;
        Bitmap step = now.copy(Bitmap.Config.ARGB_8888, true);
        android.graphics.Canvas c = new android.graphics.Canvas(step);
        float x = in.x * step.getWidth();
        float y = in.y * step.getHeight();
        float r = step.getWidth() / 14f;
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(r / 4);
        p.setColor(0xFFFF3B30);
        c.drawCircle(x, y, r, p);
        p.setStyle(android.graphics.Paint.Style.FILL);
        p.setColor(0xFFFF3B30);
        float bx = Math.min(step.getWidth() - r, Math.max(r, x + r * 1.4f));
        float by = Math.max(r, y - r * 1.4f);
        c.drawCircle(bx, by, r * 0.75f, p);
        p.setColor(0xFFFFFFFF);
        p.setTextSize(r);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        p.setFakeBoldText(true);
        c.drawText(String.valueOf(guideShots.size() + 1), bx, by + r * 0.35f, p);
        guideShots.add(step);
    }

    /** One chat line as shown on the phone. */
    static final class ChatLine {
        final int from;
        final int target;
        final String fromName;
        final String text;
        final long at = System.currentTimeMillis();

        ChatLine(int from, int target, String fromName, String text) {
            this.from = from;
            this.target = target;
            this.fromName = fromName;
            this.text = text;
        }
    }

    static volatile MeetingSession current;

    private static final int SILENCE = 300;
    private static final long KEEP_SENDING_MS = 400;

    final Context app;
    final String myName;
    final String code;
    final boolean isHost;
    private final RoomHub hub;
    private final RoomClient client;
    final AudioMixer mixer = new AudioMixer();

    volatile int myId = -1;
    volatile List<Room.Person> people = new ArrayList<>();
    final Map<Integer, Bitmap> screens = new ConcurrentHashMap<>();
    final Map<Integer, Bitmap> cameras = new ConcurrentHashMap<>();
    /** For a host: whether people on other networks can join ("" when not asked for). */
    volatile String internetStatus = "";
    final boolean viaInternet;
    final Set<Integer> controlling = ConcurrentHashMap.newKeySet();
    volatile boolean micOn;
    volatile boolean sharing;
    volatile boolean cameraOn;
    volatile Ui ui;

    // Meeting extras (chat, hands, host controls, polls, whiteboard)
    final java.util.List<ChatLine> chat = new java.util.concurrent.CopyOnWriteArrayList<>();
    volatile int unreadChat;
    volatile int roomFlags;
    volatile Set<Integer> speaking = java.util.Collections.emptySet();
    volatile java.util.List<Room.Waiting> waitList = java.util.Collections.emptyList();
    volatile boolean waiting;
    /** When this person entered the meeting (for the timer on screen). */
    final long startedAt = System.currentTimeMillis();
    volatile boolean handUp;
    volatile Room.Poll poll;
    final Set<Integer> votedPolls = ConcurrentHashMap.newKeySet();
    final java.util.List<Room.Stroke> strokes = new java.util.concurrent.CopyOnWriteArrayList<>();

    // Captions and breakout rooms
    /** Latest caption per person: {text, time}. */
    final Map<Integer, String[]> captions = new ConcurrentHashMap<>();
    volatile boolean showCaptions = true;
    private volatile CaptionEngine captionEngine;
    private long lastPartialSent;
    volatile int myRoom;
    /** Webinar: how many people only watch (they are not in the people list). */
    volatile int attendeeCount;
    /** This person's meeting history (on this device only). Starts once actually in the meeting. */
    private volatile MeetingLog log;

    private volatile boolean speakerOn;
    private AudioTrack track;
    private AudioRecord recorder;

    /** Hosts a meeting. With a server address, people on any network can also join with the code. */
    static MeetingSession host(Context c, String name, String server) throws IOException {
        return host(c, name, server, null);
    }

    /** Hosts with a fixed code (a scheduled meeting), or a new code when {@code fixedCode} is null. */
    static MeetingSession host(Context c, String name, String server, String fixedCode) throws IOException {
        return host(c, name, server, fixedCode, false);
    }

    /** A real meeting (not remote help) starts with the waiting room on, like Zoom and Google Meet. */
    static MeetingSession host(Context c, String name, String server, String fixedCode, boolean waitingRoom)
            throws IOException {
        return host(c, name, server, fixedCode, waitingRoom, false);
    }

    /** Kindesk Fleet: this phone controls many phones; their screens come only here. */
    static MeetingSession hostFleet(Context c, String name, String server) throws IOException {
        MeetingSession s = host(c, name, server, null, false, true);
        s.mode = "Kindesk Fleet";
        return s;
    }

    private static MeetingSession host(Context c, String name, String server, String fixedCode, boolean waitingRoom,
            boolean fleet) throws IOException {
        String code = fixedCode != null ? fixedCode : SecureChannel.newCode();
        RoomHub hub = new RoomHub(code);
        if (fleet) hub.startAsFleet();
        if (waitingRoom) hub.startWithWaitingRoom();
        hub.start(Room.PORT);
        MeetingSession s = new MeetingSession(c, name, "127.0.0.1", null, code, hub);
        s.hostedFleet = fleet;
        Usage.count(c, fleet ? "fleet_started" : "meeting_hosted");
        if (server != null && !server.trim().isEmpty()) s.openToInternet(server.trim());
        return s;
    }

    /** Joins a meeting: with a host address on the same Wi-Fi, or with no address through the internet server. */
    static MeetingSession join(Context c, String name, String host, String code, String server) {
        boolean internet = host == null || host.trim().isEmpty();
        return new MeetingSession(c, name, internet ? null : host.trim(), internet ? server : null, code, null);
    }

    private MeetingSession(Context c, String name, String host, String server, String code, RoomHub hub) {
        this.app = c.getApplicationContext();
        this.myName = Room.cleanName(name);
        this.code = code;
        this.hub = hub;
        this.isHost = hub != null;
        this.viaInternet = host == null;
        this.client = new RoomClient(this);
        current = this;
        startSpeaker();
        if (host == null) {
            client.connectViaInternet(server, code, myName, Room.KIND_ANDROID);
        } else {
            client.connect(host, Room.PORT, code, myName, Room.KIND_ANDROID);
        }
    }

    private void openToInternet(String server) {
        internetStatus = "Connecting to the Kindesk server… (up to a minute the first time)";
        hub.keepOpenToInternet(server, new RoomHub.RelayStatus() {
            @Override
            public void onRelayClosed(String reason) {
                internetStatus = "Reconnecting to the Kindesk server… (" + reason + ")";
                Ui u = ui;
                if (u != null) u.refresh();
            }

            @Override
            public void onRelayReady() {
                internetStatus = "Ready: anyone with the link or code can join";
                Ui u = ui;
                if (u != null) u.refresh();
            }
        });
    }

    Room.Person person(int id) {
        for (Room.Person p : people) {
            if (p.id == id) return p;
        }
        return null;
    }

    // ------------------------------------------------------------------ voice

    private void startSpeaker() {
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            // Earbuds if connected, else the loudspeaker; follows earbuds connecting and disconnecting.
            AudioRoute.start(app, () -> {
                Ui u = ui;
                if (u != null) u.refresh();
            });
            int min = AudioTrack.getMinBufferSize(Room.SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(Room.SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(min, Room.FRAME_BYTES * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            t.play();
            track = t;
            holdAudioFocus(am);
            speakerOn = true;
            Thread th = new Thread(() -> {
                while (speakerOn) {
                    byte[] out = mixer.mix();
                    t.write(out, 0, out.length); // waits ~20 ms, keeping time
                }
            }, "kindesk-speaker");
            th.setDaemon(true);
            th.start();
        } catch (Exception ignored) {
            // No speaker available: meeting still works without sound.
        }
    }

    /** Needs the microphone permission already granted. Returns false if the mic could not start. */
    boolean setMic(boolean on) {
        if (!on) {
            micOn = false;
            releaseEffects();
            AudioRecord r = recorder;
            recorder = null;
            if (r != null) {
                try {
                    r.stop();
                } catch (Exception ignored) {
                    // Already stopped.
                }
                r.release();
            }
            client.sendState(sharing, false, cameraOn);
            return true;
        }
        if (micOn) return true;
        try {
            int min = AudioRecord.getMinBufferSize(Room.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    Room.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min, Room.FRAME_BYTES * 4));
            if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                r.release();
                return false;
            }
            r.startRecording();
            cleanVoice(r.getAudioSessionId());
            recorder = r;
            micOn = true;
            Thread th = new Thread(() -> {
                byte[] buf = new byte[Room.FRAME_BYTES];
                long lastLoud = 0;
                while (micOn) {
                    int n = r.read(buf, 0, buf.length);
                    if (n <= 0) continue;
                    CaptionEngine ce = captionEngine;
                    if (ce != null) ce.feed(buf, n);
                    long now = System.currentTimeMillis();
                    if (Room.loudness(buf, n) >= SILENCE) lastLoud = now;
                    if (now - lastLoud <= KEEP_SENDING_MS) {
                        byte[] packet = new byte[n];
                        System.arraycopy(buf, 0, packet, 0, n);
                        client.sendAudio(packet);
                    }
                }
            }, "kindesk-mic");
            th.setDaemon(true);
            th.start();
            client.sendState(sharing, true, cameraOn);
            return true;
        } catch (Exception e) {
            micOn = false;
            return false;
        }
    }

    // ------------------------------------------------------------------ screen + control

    void setSharing(boolean on) {
        if (on && !sharing && Tools.on(app, "scamradar") && onPhoneCall(app)) {
            ScamRadar.tellFamily(app, server(), Lang.t("The screen was shared during a phone call. Please call and check."));
        }
        sharing = on;
        if (!on) {
            RemoteControlService svc = RemoteControlService.instance;
            if (svc != null) svc.hideMarks();
            screens.remove(myId);
            if (controlledBy >= 0) clearControlledBy("Control ended because screen sharing stopped.");
        }
        client.sendState(on, micOn, cameraOn);
        int after = allowAfterShare;
        if (on && after >= 0) {
            allowAfterShare = -1;
            if (pendingControlFrom == after) allowControl(after); // the owner already tapped "Share and allow"
        }
        Ui u = ui;
        if (u != null) u.refresh();
    }

    // ------------------------------------------------------------------ Kindesk Fleet

    /** On a fleet phone: slowest gap between screen pictures while idle (0 = not in a fleet). */
    volatile long fleetGap;
    /** On a fleet phone: send pictures at normal speed until this time (someone is tapping on it). */
    volatile long fleetBoostUntil;
    /** On the controller: every tap, swipe, key and text goes to all phones I control, not just the one I see. */
    volatile boolean mirrorAll;
    /** The session that just closed by itself (for reconnecting after a network drop). */
    static volatile MeetingSession lastClosed;
    /** The owner tapped "Share and allow": allow this person as soon as sharing starts (-1 = none). */
    volatile int allowAfterShare = -1;

    @Override
    public void onControlAccess(int targetId, byte access) {
        Byte before = accessTo.put(targetId, access);
        Ui u = ui;
        if (u != null) {
            String who = nameOf(targetId);
            if (access == Room.ACCESS_VIEW) {
                u.toast(Lang.t("{name} chose \"Only show my screen\": you can watch and guide by voice, but not tap. "
                        + "To control, ask them to choose \"Let them control my phone\".", who));
            } else if (access == Room.ACCESS_TAP) {
                u.toast(Lang.t("{name} allowed tapping only: you can press buttons but not type.", who));
            } else if (before != null && before != access) {
                u.toast(Lang.t("{name} gave you full control.", who));
            }
            u.refresh();
        }
    }

    @Override
    public void onFleet(int gapMs) {
        fleetGap = Math.max(250, Math.min(gapMs, 5000));
        mode = "Kindesk Fleet";
        Ui u = ui;
        if (u != null) u.refresh();
    }

    /** Asks every phone in the meeting that I do not control yet. Each owner still taps Allow. */
    int requestControlAll() {
        int n = 0;
        for (Room.Person p : people) {
            if (p.id == myId || !p.isPhone() || controlling.contains(p.id)) continue;
            askedControl.add(p.id);
            client.requestControl(p.id);
            n++;
        }
        return n;
    }

    /** The phones an action goes to: the one I am looking at, or all of them when "same tap on all" is on. */
    private java.util.List<Integer> targets(int targetId) {
        java.util.List<Integer> list = new java.util.ArrayList<>();
        if (!controlling.contains(targetId)) return list;
        list.add(targetId);
        if (mirrorAll) {
            for (Integer id : controlling) {
                if (id != targetId) list.add(id);
            }
        }
        return list;
    }

    void setCameraOn(boolean on) {
        cameraOn = on;
        if (!on) cameras.remove(myId);
        client.sendState(sharing, micOn, on);
        Ui u = ui;
        if (u != null) u.refresh();
    }

    void sendCameraPicture(byte[] jpeg, Bitmap preview) {
        if (preview != null) cameras.put(myId, preview);
        client.sendCamera(jpeg);
        Ui u = ui;
        if (u != null) u.onScreen(myId);
    }

    // Guide maker (Share & See): while on, a picture is kept each time my shared screen settles on something new.
    volatile boolean guideRecording;
    final List<Bitmap> guideShots = java.util.Collections.synchronizedList(new ArrayList<>());
    private int[] guideSig;
    private long guideChangedAt;
    private int[] guidePending;
    private Bitmap guidePendingShot;

    void startGuide() {
        guideShots.clear();
        guideSig = null;
        guidePending = null;
        guidePendingShot = null;
        guideRecording = true;
    }

    private void maybeGuideShot(Bitmap preview) {
        if (!guideRecording || preview == null || MeetingActivity.inFront || guideShots.size() >= 30) return;
        int[] sig = signature(preview);
        if (sig == null) return;
        long now = System.currentTimeMillis();
        if (guidePending == null || differ(sig, guidePending) > 6) { // still moving: wait for it to settle
            guidePending = sig;
            guidePendingShot = preview;
            guideChangedAt = now;
            return;
        }
        if (now - guideChangedAt < 1200 || guidePendingShot == null) return; // keep it only after it stays still
        if (guideSig == null || differ(guidePending, guideSig) > 10) {
            try {
                guideShots.add(guidePendingShot.copy(Bitmap.Config.ARGB_8888, false));
                guideSig = guidePending;
                Ui u = ui;
                if (u != null) u.refresh();
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // Skip this one.
            }
        }
        guidePendingShot = null;
    }

    /** A tiny grey copy of the screen, to tell whether it changed. */
    private static int[] signature(Bitmap b) {
        try {
            Bitmap s = Bitmap.createScaledBitmap(b, 12, 20, true);
            int[] px = new int[240];
            s.getPixels(px, 0, 12, 0, 0, 12, 20);
            if (s != b) s.recycle();
            for (int i = 0; i < px.length; i++) {
                int c = px[i];
                px[i] = (((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255)) / 3;
            }
            return px;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int differ(int[] a, int[] b) {
        long sum = 0;
        for (int i = 0; i < a.length && i < b.length; i++) sum += Math.abs(a[i] - b[i]);
        return (int) (sum / Math.max(1, a.length));
    }

    void sendFrame(byte[] jpeg, Bitmap preview) {
        if (preview != null) screens.put(myId, preview);
        maybeGuideShot(preview);
        client.sendScreen(jpeg);
        Ui u = ui;
        if (u != null) u.onScreen(myId);
    }

    void requestControl(int targetId) {
        askedControl.add(targetId);
        controlState.remove(targetId);
        client.requestControl(targetId);
    }

    /** Phones I asked to control that have not answered yet (for the Fleet screen). */
    final java.util.Set<Integer> askedControl = ConcurrentHashMap.newKeySet();

    void stopControl(int targetId) {
        controlling.remove(targetId);
        client.endControl(targetId);
        Ui u = ui;
        if (u != null) u.refresh();
    }

    /** A tap on a computer I am allowed to control becomes a left click there. */
    void tap(int targetId, float x, float y) {
        for (int id : targets(targetId)) client.sendInput(id, new Room.Input(Room.IN_CLICK, x, y, id == targetId ? 1 : 2));
    }

    /** Which home-screen module started this session (shown as the screen title). */
    String mode = "";

    void leave() {
        client.leave();
        shutDown();
    }

    /** For the owner's usage counts: was remote control part of this session? */
    volatile boolean wasHelp;
    volatile boolean hostedFleet;
    private boolean usageCounted;

    private void countUsage() {
        if (usageCounted) return;
        usageCounted = true;
        long ms = System.currentTimeMillis() - startedAt;
        String kind = fleetGap > 0 || hostedFleet ? "fleet" : wasHelp ? "help" : "meeting";
        Usage.time(app, kind, ms);
        if (sharing) Usage.count(app, "share_screen");
        Plans.refresh(app, server(), null);
    }

    private void shutDown() {
        countUsage();
        if (controlledBy >= 0) clearControlledBy(null);
        RemoteControlService rcs = RemoteControlService.instance;
        if (rcs != null) rcs.hideMarks();
        teaching = false;
        MeetingLog l = log;
        log = null;
        if (l != null) l.end();
        CaptionEngine ce = captionEngine;
        captionEngine = null;
        if (ce != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(ce::stop);
        setMicQuietly();
        speakerOn = false;
        AudioTrack t = track;
        track = null;
        if (t != null) {
            try {
                t.stop();
            } catch (Exception ignored) {
                // Already stopped.
            }
            t.release();
        }
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            AudioRoute.stop(app);
            if (focusReq != null && android.os.Build.VERSION.SDK_INT >= 26) am.abandonAudioFocusRequest((android.media.AudioFocusRequest) focusReq);
            focusReq = null;
            am.setMode(AudioManager.MODE_NORMAL);
        } catch (Exception ignored) {
            // Ignore.
        }
        if (hub != null) hub.stop();
        if (current == this) current = null;
        MeetingService.stopAll(app);
    }

    // ------------------------------------------------------------------ clean voice, phone calls, weak network

    private final List<android.media.audiofx.AudioEffect> effects = new ArrayList<>();

    /** Echo cancelling, noise removal and steady loudness: needed because meetings play on the loudspeaker. */
    private void cleanVoice(int sessionId) {
        releaseEffects();
        try {
            if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                android.media.audiofx.AudioEffect e = android.media.audiofx.AcousticEchoCanceler.create(sessionId);
                if (e != null) {
                    e.setEnabled(true);
                    effects.add(e);
                }
            }
            if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                android.media.audiofx.AudioEffect e = android.media.audiofx.NoiseSuppressor.create(sessionId);
                if (e != null) {
                    e.setEnabled(true);
                    effects.add(e);
                }
            }
            if (android.media.audiofx.AutomaticGainControl.isAvailable()) {
                android.media.audiofx.AudioEffect e = android.media.audiofx.AutomaticGainControl.create(sessionId);
                if (e != null) {
                    e.setEnabled(true);
                    effects.add(e);
                }
            }
        } catch (RuntimeException ignored) {
            // This phone has no voice cleaning: the meeting still works.
        }
    }

    private void releaseEffects() {
        synchronized (effects) {
            for (android.media.audiofx.AudioEffect e : effects) {
                try {
                    e.release();
                } catch (RuntimeException ignored) {
                    // Already gone.
                }
            }
            effects.clear();
        }
    }

    /** A normal phone call came: the meeting pauses (mic off, sound off) and comes back when the call ends. */
    volatile boolean pausedForCall;
    private boolean micBeforeCall;
    private Object focusReq;
    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    private void holdAudioFocus(AudioManager am) {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        try {
            android.media.AudioFocusRequest r = new android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setOnAudioFocusChangeListener(this::onAudioFocus, mainHandler)
                    .build();
            focusReq = r;
            am.requestAudioFocus(r);
        } catch (RuntimeException ignored) {
            // Works without focus.
        }
    }

    private void onAudioFocus(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT || change == AudioManager.AUDIOFOCUS_LOSS) {
            // Only a real phone call pauses the meeting (not a voice note or an alarm): check the call state.
            if (onPhoneCall(app)) pauseForCall();
            else mainHandler.postDelayed(() -> {
                if (onPhoneCall(app)) pauseForCall();
            }, 900);
        } else if (change == AudioManager.AUDIOFOCUS_GAIN && pausedForCall) {
            resumeAfterCall();
        }
    }

    private void pauseForCall() {
        if (pausedForCall || !speakerOn) return;
        pausedForCall = true;
        micBeforeCall = micOn;
        if (micOn) setMic(false);
        AudioTrack t = track;
        if (t != null) t.setVolume(0f);
        Ui u = ui;
        if (u != null) {
            u.toast(Lang.t("Phone call: your microphone is paused. You stay in the meeting."));
            u.refresh();
        }
        mainHandler.postDelayed(callWatch, 3000);
    }

    /** Some phones never give the sound back after a call: check every few seconds too. */
    private final Runnable callWatch = new Runnable() {
        @Override
        public void run() {
            if (!pausedForCall || !speakerOn) return;
            if (onPhoneCall(app)) mainHandler.postDelayed(this, 3000);
            else resumeAfterCall();
        }
    };

    private void resumeAfterCall() {
        if (!pausedForCall) return;
        pausedForCall = false;
        mainHandler.removeCallbacks(callWatch);
        if (!speakerOn) return;
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            AudioRoute.set(app, AudioRoute.current());
        } catch (RuntimeException ignored) {
            // Keep going.
        }
        AudioTrack t = track;
        if (t != null) t.setVolume(1f);
        boolean mic = micBeforeCall && app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (mic) setMic(true);
        Ui u = ui;
        if (u != null) {
            u.toast(Lang.t(mic ? "Back in the meeting. Microphone on." : "Back in the meeting."));
            u.refresh();
        }
    }

    /** Data saver from the More menu: always send small pictures. */
    volatile boolean dataSaver;
    /** When the helper last tapped or swiped this phone (uptime ms). */
    volatile long lastInputAt;
    private int steadyLevel;
    private long levelSince;
    private int levelSeen = -1;

    /**
     * 0 good, 1 slow, 2 weak (or data saver): screens and camera pictures get smaller as it drops. Changes only
     * after the network stays that way for a while, so the picture doesn't flicker between sharp and blurry.
     */
    synchronized int netLevel() {
        if (dataSaver) return 2;
        int raw = client.netLevel();
        long now = android.os.SystemClock.uptimeMillis();
        if (raw != levelSeen) {
            levelSeen = raw;
            levelSince = now;
        }
        long hold = raw > steadyLevel ? 3000 : 8000; // drop quality after 3 s of trouble, recover after 8 s of calm
        if (raw != steadyLevel && now - levelSince >= hold) steadyLevel = raw;
        return steadyLevel;
    }

    private void setMicQuietly() {
        micOn = false;
        releaseEffects();
        AudioRecord r = recorder;
        recorder = null;
        if (r != null) {
            try {
                r.stop();
            } catch (Exception ignored) {
                // Already stopped.
            }
            r.release();
        }
    }

    // ------------------------------------------------------------------ extras: my role and actions

    Room.Person me() {
        return person(myId);
    }

    boolean amMod() {
        Room.Person p = me();
        return p != null && p.isMod();
    }

    boolean amHost() {
        Room.Person p = me();
        return p != null && p.host;
    }

    boolean flag(int f) {
        return (roomFlags & f) != 0;
    }

    /** Chat is open to me unless the host limited it to hosts and co-hosts. */
    boolean canChat() {
        return !flag(Room.F_CHAT_LOCKED) || amMod();
    }

    boolean canShare() {
        return !flag(Room.F_SHARE_LOCKED) || amMod();
    }

    String nameOf(int id) {
        Room.Person p = person(id);
        return p != null ? p.name : "Someone";
    }

    void sendChat(int target, String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return;
        if (t.length() > Room.MAX_CHAT) t = t.substring(0, Room.MAX_CHAT);
        client.sendChat(target, t);
        Usage.count(app, "chat");
    }

    void setHand(boolean up) {
        handUp = up;
        client.setHand(up);
    }

    void react(int index) {
        client.sendReaction(index);
    }

    void host(byte cmd, int target, boolean on) {
        client.hostCommand(cmd, target, on);
    }

    void startPoll(String question, java.util.List<String> options) {
        client.startPoll(question, options);
    }

    void vote(int pollId, int option) {
        votedPolls.add(pollId);
        client.votePoll(pollId, option);
    }

    void draw(int color, float width, float[] points) {
        strokes.add(new Room.Stroke(myId, color | 0xFF000000, width, points));
        client.sendStroke(color, width, points);
    }

    void refreshBoard() {
        strokes.clear();
        client.requestBoard();
    }

    private void extras(String toast) {
        Ui u = ui;
        if (u != null) u.extrasChanged(toast);
    }

    // ------------------------------------------------------------------ captions, recording, breakout

    boolean recording() {
        return flag(Room.F_RECORDING);
    }

    /** Webinar mode: only the host and panelists talk and share; the rest watch. */
    boolean webinar() {
        return flag(Room.F_WEBINAR);
    }

    /** I am in the audience of a webinar (not the host or a panelist). */
    boolean attendee() {
        return webinar() && !amMod();
    }

    boolean notesBeingTaken() {
        return flag(Room.F_NOTES);
    }

    /** Am I the one taking notes on this phone? */
    boolean myNotesOn() {
        MeetingLog l = log;
        return l != null && l.notesOn();
    }

    /** Host or co-host: start or stop taking notes on this phone. Everyone is told. */
    void setMyNotes(boolean on) {
        MeetingLog l = log;
        if (l == null) return;
        l.notes(on);
        client.setNotes(on);
    }

    String notesSoFar() {
        MeetingLog l = log;
        return l == null ? null : l.notesText();
    }

    void setWebinar(boolean on) {
        client.setWebinar(on);
    }

    int roomCount() {
        return Room.breakoutCount(roomFlags);
    }

    boolean myCaptionsOn() {
        CaptionEngine ce = captionEngine;
        return ce != null && ce.isRunning();
    }

    /** Turns making captions of MY speech on or off. Call on the main thread. */
    void setMyCaptions(boolean on) {
        if (!on) {
            CaptionEngine ce = captionEngine;
            captionEngine = null;
            if (ce != null) ce.stop();
            return;
        }
        if (captionEngine != null) return;
        CaptionEngine ce = new CaptionEngine(app, new CaptionEngine.Listener() {
            @Override
            public void onCaption(String text, boolean isFinal) {
                if (!micOn) return; // captions only while my microphone is on
                long now = System.currentTimeMillis();
                if (!isFinal && now - lastPartialSent < 300) return;
                lastPartialSent = now;
                client.sendCaption(text, isFinal);
                if (isFinal) {
                    MeetingLog l = log;
                    if (l != null) l.said(myName, text);
                }
                captions.put(myId, new String[]{text, String.valueOf(now)});
                Ui u = ui;
                if (u != null) u.captionsChanged();
            }

            @Override
            public void onCaptionsUnavailable(String reason) {
                captionEngine = null;
                extras(reason);
            }
        });
        captionEngine = ce;
        ce.start();
    }

    void openBreakout(int rooms) {
        client.openBreakout(rooms, true);
    }

    void moveToRoom(int personId, int room) {
        client.moveToRoom(personId, room);
    }

    void closeBreakout() {
        client.closeBreakout();
    }

    void messageAllRooms(String text) {
        if (text != null && !text.trim().isEmpty()) client.broadcastToRooms(text.trim());
    }

    // ------------------------------------------------------------------ room events

    @Override
    public void onJoined(int id) {
        myId = id;
        waiting = false;
        if (log == null) log = MeetingLog.start(app.getFilesDir(), code, isHost);
        client.sendState(sharing, micOn, cameraOn);
        Ui u = ui;
        if (u != null) {
            u.toast(isHost ? "Meeting started. Share the address and code with others." : "You joined the meeting.");
            u.refresh();
        }
    }

    @Override
    public void onRoster(List<Room.Person> list) {
        people = list;
        MeetingLog l = log;
        if (l != null) l.roster(list);
        Room.Person me = person(myId);
        int room = me != null ? me.room : 0;
        if (room != myRoom) {
            myRoom = room;
            extras(room == 0 ? "You are back in the main room." : "You are now in breakout room " + room + ".");
        }
        for (Integer id : screens.keySet()) {
            Room.Person p = person(id);
            if (p == null || (!p.sharing && id != myId)) screens.remove(id);
        }
        for (Integer id : cameras.keySet()) {
            Room.Person p = person(id);
            if (p == null || (!p.cameraOn && id != myId)) cameras.remove(id);
        }
        for (Integer id : controlling) {
            Room.Person p = person(id);
            if (p == null || !p.canBeControlled()) controlling.remove(id);
        }
        Ui u = ui;
        if (u != null) u.refresh();
    }

    @Override
    public void onScreen(int fromId, byte[] jpeg) {
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (b == null) return;
        screens.put(fromId, b);
        Ui u = ui;
        if (u != null) u.onScreen(fromId);
    }

    @Override
    public void onCamera(int fromId, byte[] jpeg) {
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (b == null) return;
        cameras.put(fromId, b);
        Ui u = ui;
        if (u != null) u.onScreen(fromId);
    }

    @Override
    public void onChat(int fromId, int targetId, String text) {
        if (targetId == Room.CHAT_BROADCAST) {
            chat.add(new ChatLine(fromId, -1, nameOf(fromId), "[To all rooms] " + text));
            extras("Message to all rooms from " + nameOf(fromId) + ": " + text);
            return;
        }
        chat.add(new ChatLine(fromId, targetId, nameOf(fromId), text));
        MeetingLog l = log;
        if (l != null) {
            l.chat();
            if (targetId < 0) l.chatLine(nameOf(fromId), text);
        }
        while (chat.size() > 300) chat.remove(0);
        if (fromId != myId) {
            unreadChat++;
            extras((targetId >= 0 ? "(private) " : "") + nameOf(fromId) + ": "
                    + (text.length() > 60 ? text.substring(0, 60) + "…" : text));
        } else {
            extras(null);
        }
    }

    @Override
    public void onCaption(int fromId, boolean isFinal, String text) {
        if (isFinal) {
            MeetingLog l = log;
            if (l != null) l.said(nameOf(fromId), text);
        }
        captions.put(fromId, new String[]{text, String.valueOf(System.currentTimeMillis())});
        Ui u = ui;
        if (u != null) u.captionsChanged();
        if (isFinal && captionLang != null && fromId != myId) translateCaption(fromId, text);
    }

    @Override
    public void onReaction(int fromId, int index) {
        if (index < 0 || index >= Room.REACTIONS.length) return;
        extras(nameOf(fromId) + " " + Room.REACTIONS[index]);
    }

    @Override
    public void onRoomState(int flags) {
        int before = roomFlags;
        roomFlags = flags;
        MeetingLog l = log;
        if (l != null) l.recording((flags & Room.F_RECORDING) != 0);
        String note = null;
        if ((flags & Room.F_RECORDING) != (before & Room.F_RECORDING)) {
            note = (flags & Room.F_RECORDING) != 0 ? "This meeting is being recorded." : "Recording stopped.";
        } else if ((flags & Room.F_WEBINAR) != (before & Room.F_WEBINAR)) {
            note = (flags & Room.F_WEBINAR) != 0 ? "This is now a webinar: the host and panelists speak, everyone else "
                    + "watches and can ask questions in chat." : "Webinar ended: everyone can talk and share again.";
        } else if ((flags & Room.F_NOTES) != (before & Room.F_NOTES)) {
            note = (flags & Room.F_NOTES) != 0 ? "The host is taking meeting notes (captions and public chat) on their device."
                    : "Meeting notes stopped.";
        } else if (Room.breakoutCount(flags) != Room.breakoutCount(before)) {
            note = Room.breakoutCount(flags) > 0 ? "Breakout rooms are open." : "Breakout rooms are closed.";
        } else if ((flags & Room.F_CHAT_LOCKED) != (before & Room.F_CHAT_LOCKED)) {
            note = (flags & Room.F_CHAT_LOCKED) != 0 ? "The host limited chat to hosts." : "Everyone can chat again.";
        } else if ((flags & Room.F_SHARE_LOCKED) != (before & Room.F_SHARE_LOCKED)) {
            note = (flags & Room.F_SHARE_LOCKED) != 0 ? "Only hosts can share now." : "Everyone can share again.";
        }
        extras(note);
        Ui u = ui;
        if (u != null) u.refresh();
    }

    @Override
    public void onSpeaking(Set<Integer> ids) {
        speaking = ids;
        Ui u = ui;
        if (u != null) u.refresh();
    }

    @Override
    public void onModAction(byte action) {
        if (action == Room.ACT_MUTE) {
            if (micOn) {
                setMic(false);
                MeetingService.update(app);
            }
            extras(attendee() ? "In this webinar only the speakers talk. Raise your hand to ask to speak."
                    : "The host muted you. Tap Mic to talk again.");
        } else if (action == Room.ACT_CAMERA_OFF) {
            if (cameraOn) {
                app.startService(new android.content.Intent(app, MeetingService.class)
                        .setAction(MeetingService.ACTION_CAMERA_OFF));
            }
            extras(webinar() ? "In this webinar only the speakers show their camera." : "The host turned your camera off.");
        } else if (action == Room.ACT_STOP_SHARE) {
            if (sharing) {
                app.startService(new android.content.Intent(app, MeetingService.class)
                        .setAction(MeetingService.ACTION_STOP_SHARE));
            }
            extras("The host stopped your screen sharing.");
        }
        Ui u = ui;
        if (u != null) u.refresh();
    }

    @Override
    public void onAttendees(int count) {
        attendeeCount = count;
        Ui u = ui;
        if (u != null) u.refresh();
    }

    @Override
    public void onWaiting() {
        waiting = true;
        Ui u = ui;
        if (u != null) u.refresh();
    }

    @Override
    public void onWaitList(java.util.List<Room.Waiting> list) {
        boolean more = list.size() > waitList.size();
        waitList = list;
        extras(more && !list.isEmpty() ? list.get(list.size() - 1).name + " is waiting to join." : null);
        Ui u = ui;
        if (u != null) u.refresh();
    }

    @Override
    public void onPoll(Room.Poll p) {
        Room.Poll before = poll;
        poll = p;
        MeetingLog l = log;
        if (l != null) l.poll(p);
        boolean isNew = p != null && (before == null || before.id != p.id);
        extras(isNew && p.open ? "New poll: " + p.question : null);
    }

    @Override
    public void onWhiteboard(int fromId, byte op, Room.Stroke stroke) {
        if (stroke != null) {
            strokes.add(stroke); // the hub never echoes my own new strokes, only sends them back on a resync
        } else {
            strokes.clear();
        }
        extras(null);
    }

    @Override
    public void onAudio(int fromId, byte[] pcm) {
        mixer.add(fromId, pcm);
    }

    @Override
    public void onControlRequest(int fromId) {
        String name = nameOf(fromId);
        if (Tools.on(app, "scamradar")) {
            boolean call = onPhoneCall(app);
            if (call || !trustedForControl()) {
                ScamRadar.tellFamily(app, server(), call
                        ? Lang.t("{name} asked to control the phone during a phone call. This is how most scams work.",
                        name)
                        : Lang.t("Someone outside the family ({name}) asked to control the phone.", name));
            }
        }
        // One clear flow: the request waits here (never an automatic "no") while this phone gets ready,
        // and the helper is told each step.
        pendingControlFrom = fromId;
        reported.clear();
        workedReported = false;
        report("c_ask");
        askPending();
    }

    // Problem reports: one count per step and request (only when "Help improve Kindesk" is on). With the phone's
    // brand and model, these show the owner which phones fail and why. Nothing about people or screens is sent.
    private final java.util.Set<String> reported = new java.util.HashSet<>();
    private boolean workedReported;

    private void report(String key) {
        if (reported.add(key)) Usage.count(app, key);
    }

    /** Shows the next step for the waiting request: switch on remote help, or the Allow window. */
    void askPending() {
        int fromId = pendingControlFrom;
        if (fromId < 0 || person(fromId) == null) return;
        String name = nameOf(fromId);
        Ui u = ui;
        if (!RemoteControlService.isOn(app) || RemoteControlService.instance == null) {
            client.sendControlStatus(fromId, Room.CS_SETUP);
            report(RemoteControlService.isOn(app) ? "c_stopped" : "c_setup");
            bringToFront();
            if (u != null) u.needControlSetup(name);
            else notifyOwner(Lang.t("{name} wants to help. Open Kindesk and switch on remote help.", name));
            return;
        }
        boolean call = onPhoneCall(app);
        if (call) report("c_call");
        client.sendControlStatus(fromId, call ? Room.CS_CALL : u == null ? Room.CS_AWAY : Room.CS_CHOOSING);
        bringToFront();
        if (u == null) {
            notifyOwner(Lang.t("{name} asks to control this phone. Open Kindesk to allow or refuse.", name));
        } else if (!sharing) {
            u.askShareAndAllow(fromId, name); // share the screen and allow, from the same window
        } else {
            u.askAllowControl(fromId, name);
        }
    }

    /** Back in Kindesk (e.g. from Settings): carry on with a waiting request by itself. */
    void resumePending() {
        if (pendingControlFrom < 0) return;
        if (RemoteControlService.isOn(app) && RemoteControlService.instance != null) askPending();
    }

    /** Tells the helper what is happening here (Room.CS_). */
    void controlStatus(int helperId, byte state) {
        if (helperId >= 0) client.sendControlStatus(helperId, state);
        if (state == Room.CS_NO_SHARE) report("c_noshare");
    }

    /** Helper's side: where each phone I asked is up to (Room.CS_). */
    final Map<Integer, Byte> controlState = new ConcurrentHashMap<>();

    @Override
    public void onControlStatus(int fromId, byte state) {
        controlState.put(fromId, state);
        Ui u = ui;
        if (u != null) u.refresh();
    }

    /**
     * The owner is usually in another app (the form they need help with) when the helper asks. The Allow question
     * must be seen, so bring Kindesk to the front; after they answer it goes back to their app. Android lets an
     * app with a switched-on Accessibility service do this.
     */
    private void bringToFront() {
        if (MeetingActivity.inFront) return;
        String who = pendingControlFrom >= 0 ? nameOf(pendingControlFrom) : "Someone";
        notifyOwner(who + " asks to control this phone. Tap to answer."); // in case the phone blocks the jump
        try {
            MeetingActivity.returnAfterAnswer = true;
            Intent i = new Intent(app, MeetingActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            app.startActivity(i);
        } catch (RuntimeException e) {
            MeetingActivity.returnAfterAnswer = false;
        }
    }

    // ------------------------------------------------------------------ being helped (someone controls this phone)

    /** Who is allowed to control this phone right now (-1 = nobody). */
    volatile int controlledBy = -1;
    volatile String controlledByName;
    /** A request waiting for the owner's answer (-1 = none). */
    volatile int pendingControlFrom = -1;

    /** The owner tapped Allow. */
    /** How much the person controlling this phone may do (Room.ACCESS_), chosen by the owner. */
    volatile byte myAccess = Room.ACCESS_FULL;
    /** On the helper: what each owner allowed me (target id -> Room.ACCESS_). */
    final java.util.Map<Integer, Byte> accessTo = new ConcurrentHashMap<>();

    static String accessName(byte a) {
        return a == Room.ACCESS_VIEW ? "Watch only" : a == Room.ACCESS_TAP ? "Tap and swipe only" : "Full control";
    }

    void allowControl(int fromId, byte access) {
        if (onPhoneCall(app)) { // never during a phone call: that is how screen-sharing scams work
            refuseControl(fromId);
            return;
        }
        myAccess = trustedForControl() ? access : Room.ACCESS_VIEW;
        allowControl(fromId);
    }

    /**
     * Only someone in this phone's circle (this room uses their private circle code) may tap or type here,
     * unless the owner switched on control from outside the circle. Everyone else may only watch.
     */
    boolean trustedForControl() {
        return Circle.isCircleCode(app, code) || Profile.outsideControl(app) || fleetTrusted;
    }

    /** The owner trusted this Fleet (after their screen lock): for this session only, gone when it ends. */
    volatile boolean fleetTrusted;

    /** A normal phone call is going on (the moment scammers ask people to allow control). */
    static boolean onPhoneCall(Context c) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            int m = am == null ? AudioManager.MODE_NORMAL : am.getMode();
            return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_RINGTONE || m == 4 || m == 5;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The owner changes the access level while being helped. */
    void changeAccess(byte access) {
        myAccess = trustedForControl() ? access : Room.ACCESS_VIEW;
        access = myAccess;
        int id = controlledBy;
        if (id >= 0) client.replyControl(id, true, access);
        RemoteControlService svc = RemoteControlService.instance;
        if (svc != null && controlledByName != null) svc.showBar(controlledByName);
        MeetingLog l = log;
        if (l != null) l.event("Changed access to: " + accessName(access));
        Ui u = ui;
        if (u != null) u.refresh();
    }

    void allowControl(int fromId) {
        if (pendingControlFrom != fromId || person(fromId) == null) return;
        pendingControlFrom = -1;
        RemoteControlService svc = RemoteControlService.instance;
        if (svc == null || !sharing) {
            pendingControlFrom = fromId; // not ready yet: keep the request and show the next step
            askPending();
            return;
        }
        int before = controlledBy;
        if (before >= 0 && before != fromId) client.endControl(before); // one helper at a time
        controlledBy = fromId;
        controlledByName = nameOf(fromId);
        wasHelp = true;
        Usage.count(app, "got_help");
        client.replyControl(fromId, true, myAccess);
        svc.showBar(controlledByName);
        MeetingLog l = log;
        if (l != null) l.event("Allowed " + controlledByName + " to control this phone (" + accessName(myAccess) + ")");
        Ui u = ui;
        if (u != null) u.refresh();
    }

    /** Not now (e.g. sharing was not started): the helper already got the reason. */
    void declineQuietly(int fromId) {
        if (pendingControlFrom == fromId) pendingControlFrom = -1;
        client.replyControl(fromId, false);
    }

    void refuseControl(int fromId) {
        if (pendingControlFrom == fromId) {
            pendingControlFrom = -1;
            report("c_refused");
        }
        if (fromId >= 0) client.sendControlStatus(fromId, Room.CS_REFUSED);
        client.replyControl(fromId, false);
        MeetingLog l = log;
        if (l != null) l.event("Refused control to " + nameOf(fromId));
    }

    /** The owner tapped Stop on the red bar (or in the app). */
    void ownerStoppedControl() {
        int id = controlledBy;
        if (id < 0) return;
        String name = controlledByName;
        client.endControl(id);
        clearControlledBy(null);
        // Ask whether this person was genuine; the answer stays on this phone.
        android.content.Intent i = new android.content.Intent(app, MeetingActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MeetingActivity.EXTRA_AFTER_CONTROL, name)
                .putExtra(MeetingActivity.EXTRA_AFTER_CONTROL_ID, id);
        try {
            app.startActivity(i);
        } catch (RuntimeException ignored) {
            // The app will show the question when opened.
        }
    }

    /** "This person was not genuine": remove them (if I host), note it in History, show where to report. */
    void reportHelper(int id, String name) {
        MeetingLog l = log;
        if (l != null) l.event("Reported " + name + " as suspicious and ended their access");
        if (isHost) client.hostCommand(Room.HC_REMOVE, id, false);
    }

    private void clearControlledBy(String note) {
        int id = controlledBy;
        String name = controlledByName;
        controlledBy = -1;
        controlledByName = null;
        RemoteControlService svc = RemoteControlService.instance;
        if (svc != null) svc.hideBar();
        if (id >= 0) {
            MeetingLog l = log;
            if (l != null) l.event("Control by " + name + " ended");
        }
        if (note != null) extras(note);
        Ui u = ui;
        if (u != null) u.refresh();
    }

    private void notifyOwner(String text) {
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm.getNotificationChannel("kindesk-help") == null) {
                nm.createNotificationChannel(new android.app.NotificationChannel("kindesk-help", "Remote help requests",
                        android.app.NotificationManager.IMPORTANCE_HIGH));
            }
            android.app.PendingIntent open = android.app.PendingIntent.getActivity(app, 7,
                    new android.content.Intent(app, MeetingActivity.class)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            nm.notify(77, new android.app.Notification.Builder(app, "kindesk-help")
                    .setSmallIcon(R.drawable.ic_kindesk_small)
                    .setContentTitle("Kindesk remote help")
                    .setContentText(text)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build());
        } catch (RuntimeException ignored) {
            // Notifications are off.
        }
    }

    // ------------------------------------------------------------------ helping (I control another phone or a PC)

    /** Touches on a controlled screen: down, move and up become taps, swipes and long presses there. */
    private long lastLimitToast;

    /** False (and a short message) when the owner allowed less than this action needs. */
    private boolean accessAllows(int targetId, boolean typing) {
        Byte a = accessTo.get(targetId);
        if (a == null || a == Room.ACCESS_FULL || (a == Room.ACCESS_TAP && !typing)) return true;
        long now = System.currentTimeMillis();
        Ui u = ui;
        if (u != null && now - lastLimitToast > 4000) {
            lastLimitToast = now;
            u.toast(nameOf(targetId) + " allowed: " + accessName(a) + ". Ask them to change access if you need more.");
        }
        return mirrorAll; // in a fleet the other phones may allow it, so still send; each phone checks for itself
    }

    // ------------------------------------------------------------------ Kindesk Fleet, smart mode

    /** Same tap on all, by the button's name (true: works on any phone) or by the exact spot (same models only). */
    volatile boolean smartMirror = true;
    /** On the controller: what each Fleet phone shows ({app, screen, event}). */
    final Map<Integer, String[]> fleetStates = new ConcurrentHashMap<>();
    /** On the controller: the last button a phone could not find, by phone. */
    final Map<Integer, String> fleetMiss = new ConcurrentHashMap<>();
    /** The last smart action sent to the Fleet, for the screen. */
    volatile String lastFleetAction = "";
    private volatile int leadId = -1;
    private float downX;
    private float downY;

    // ------------------------------------------------------------------ Kindesk Tools

    // ------------------------------------------------------------------ AI mode (Kindesk Secretary)

    /** Minutes the AI wrote for this meeting (null until asked). */
    volatile String aiMinutes;
    /** Translate other people's captions into this language ("en", "hi", "mr"), or null for off. */
    volatile String captionLang;
    private final java.util.concurrent.ExecutorService aiWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicInteger aiQueued = new java.util.concurrent.atomic.AtomicInteger();

    String server() {
        String s = app.getSharedPreferences("kindesk", Context.MODE_PRIVATE).getString("server", "");
        return s == null || s.trim().isEmpty() ? Room.DEFAULT_SERVER : s;
    }

    /** What was said so far (from meeting notes, which collect live captions and chat). */
    String transcript() {
        String n = notesSoFar();
        return n == null ? "" : n;
    }

    /** Translates one finished caption from someone else, in the background; the caption line then shows it. */
    private void translateCaption(int fromId, String text) {
        String to = captionLang;
        if (to == null || text == null || text.trim().length() < 2 || aiQueued.get() > 4) return;
        aiQueued.incrementAndGet();
        aiWorker.execute(() -> {
            try {
                String[] r = Plans.ai(app, server(), "translate", text, null, null, to);
                if ("ok".equals(r[0]) && r[1] != null && current == this) {
                    captions.put(fromId, new String[] {r[1] + " \u00B7 " + to.toUpperCase(java.util.Locale.ROOT),
                            String.valueOf(System.currentTimeMillis())});
                    Ui u = ui;
                    if (u != null) u.captionsChanged();
                } else if (!"ok".equals(r[0])) {
                    captionLang = null; // stop on an error (credits used up, AI off) instead of failing every line
                    Ui u = ui;
                    if (u != null) u.toast(r[1]);
                }
            } finally {
                aiQueued.decrementAndGet();
            }
        });
    }

    /** Task tracker: {who, what, by when}, in the order they were added. */
    final List<String[]> tasks = java.util.Collections.synchronizedList(new ArrayList<>());

    void addTask(String who, String what, String when) {
        if (what == null || what.trim().isEmpty()) return;
        tasks.add(new String[] {who == null ? "" : who.trim(), what.trim(), when == null ? "" : when.trim()});
        Ui u = ui;
        if (u != null) u.refresh();
    }

    String tasksText() {
        StringBuilder b = new StringBuilder();
        synchronized (tasks) {
            int i = 1;
            for (String[] t : tasks) {
                b.append(i++).append(". ").append(t[1]);
                if (!t[0].isEmpty()) b.append(" — ").append(t[0]);
                if (!t[2].isEmpty()) b.append(" (by ").append(t[2]).append(')');
                b.append('\n');
            }
        }
        return b.toString();
    }

    /** Meeting pack: one message with who came, how long, the tasks and the notes summary, for WhatsApp. */
    String meetingPack() {
        StringBuilder b = new StringBuilder();
        java.text.DateFormat df = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,
                java.text.DateFormat.SHORT);
        long mins = Math.max(1, (System.currentTimeMillis() - startedAt) / 60_000);
        b.append("Kindesk meeting pack\n");
        b.append(df.format(new java.util.Date(startedAt))).append(" · ").append(mins).append(" min\n\n");
        b.append("People: ");
        int n = 0;
        for (Room.Person p : people) {
            if (n++ > 0) b.append(", ");
            b.append(p.name);
        }
        b.append("\n");
        String ai = aiMinutes;
        if (ai != null && !ai.trim().isEmpty()) b.append("\nAI minutes\n").append(ai.trim()).append('\n');
        String t = tasksText();
        if (!t.isEmpty()) b.append("\nTasks\n").append(t);
        String notes = notesSoFar();
        if (ai == null && notes != null && !notes.trim().isEmpty()) b.append("\nNotes\n").append(notes.trim()).append('\n');
        b.append("\nMade with Kindesk · kindesk.onrender.com/get");
        return b.toString();
    }

    boolean hasPackContent() {
        String notes = notesSoFar();
        return !tasks.isEmpty() || aiMinutes != null || (notes != null && !notes.trim().isEmpty());
    }

    /** Phone Doctor: the last health report from each phone I help (target id -> report). */
    final Map<Integer, String> doctor = new ConcurrentHashMap<>();

    /** Phone Doctor fixes: a command to one phone I control (the hub checks the permission). */
    void doctorFix(int targetId, String op) {
        if (controlling.contains(targetId)) client.sendFleetCommand(targetId, op, "");
    }

    void askDoctor(int targetId) {
        doctor.remove(targetId);
        client.sendFleetCommand(targetId, "doctor", "");
    }

    /** On the phone being helped: send its health report to the helper (works in any help session). */
    void reportDoctor(String report) {
        if (controlledBy < 0) return;
        client.sendFleetState("", "", "doctor:" + report);
    }

    // Setup recipes (Fleet): steps {op, arg} recorded from Fleet actions and smart taps
    volatile boolean recordingRecipe;
    final List<String[]> recipeSteps = java.util.Collections.synchronizedList(new ArrayList<>());
    volatile String recipeProgress = "";

    private void record(String op, String arg) {
        if (recordingRecipe && recipeSteps.size() < 60) recipeSteps.add(new String[] {op, arg == null ? "" : arg});
    }

    /** Runs a saved recipe on every phone I control, one step every few seconds. */
    void runRecipe(String name, List<String[]> steps) {
        Usage.count(app, "recipe_run");
        Thread t = new Thread(() -> {
            int i = 0;
            for (String[] st : steps) {
                if (current != this) return;
                i++;
                recipeProgress = name + ": " + Lang.t("step") + " " + i + "/" + steps.size();
                fleetCommandAll(st[0], st[1]);
                try {
                    Thread.sleep("click".equals(st[0]) || "scroll".equals(st[0]) ? 2500 : 4000);
                } catch (InterruptedException e) {
                    return;
                }
            }
            recipeProgress = name + ": " + Lang.t("done");
            Ui u = ui;
            if (u != null) u.refresh();
        }, "kindesk-recipe");
        t.setDaemon(true);
        t.start();
    }

    static java.util.LinkedHashMap<String, List<String[]>> loadRecipes(Context c) {
        java.util.LinkedHashMap<String, List<String[]>> out = new java.util.LinkedHashMap<>();
        String all = c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).getString("recipes", "");
        for (String r : all.split("\u0001")) {
            if (r.isEmpty()) continue;
            String[] parts = r.split("\u0002");
            List<String[]> steps = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                String[] st = parts[i].split("\u0003", -1);
                if (st.length == 2) steps.add(st);
            }
            out.put(parts[0], steps);
        }
        return out;
    }

    static void saveRecipe(Context c, String name, List<String[]> steps) {
        java.util.LinkedHashMap<String, List<String[]>> all = loadRecipes(c);
        all.put(name, new ArrayList<>(steps));
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, List<String[]>> e : all.entrySet()) {
            b.append(e.getKey().replaceAll("[\u0001-\u0003]", ""));
            for (String[] st : e.getValue()) b.append('\u0002').append(st[0]).append('\u0003').append(st[1]);
            b.append('\u0001');
        }
        c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit().putString("recipes", b.toString()).apply();
    }

    static void deleteRecipe(Context c, String name) {
        java.util.LinkedHashMap<String, List<String[]>> all = loadRecipes(c);
        all.remove(name);
        c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit().remove("recipes").apply();
        for (Map.Entry<String, List<String[]>> e : all.entrySet()) saveRecipe(c, e.getKey(), e.getValue());
    }

    /** Sends one smart command to every phone I control except {@code except}. */
    void fleetAll(int except, String op, String arg) {
        for (Integer id : controlling) {
            if (id == except) continue;
            Byte a = accessTo.get(id);
            if (a != null && a == Room.ACCESS_VIEW) continue;
            client.sendFleetCommand(id, op, arg);
        }
    }

    /** A Fleet action from the controller's buttons: on every phone I control. */
    void fleetCommandAll(String op, String arg) {
        record(op, arg);
        fleetMiss.clear();
        lastFleetAction = op + (arg == null || arg.isEmpty() ? "" : ": " + arg);
        fleetAll(-1, op, arg);
        Ui u = ui;
        if (u != null) u.refresh();
    }

    @Override
    public void onFleetState(int fromId, String[] st) {
        if (!controlling.contains(fromId)) return;
        if (st.length > 0 && !st[0].isEmpty()) fleetStates.put(fromId, st); // event-only reports keep the app name
        String ev = st.length > 2 ? st[2] : "";
        if (ev.startsWith("tap:") && mirrorAll && smartMirror && fromId == leadId) {
            String label = ev.substring(4).trim();
            if (!label.isEmpty()) {
                fleetMiss.clear();
                record("click", label);
                lastFleetAction = "Tapped \"" + label + "\"";
                fleetAll(fromId, "click", label); // the same button, found by name, on every other phone
            }
        } else if (ev.startsWith("doctor:")) {
            doctor.put(fromId, ev.substring(7));
            Ui du = ui;
            if (du != null) du.doctorReady(fromId);
        } else if (ev.startsWith("miss:")) {
            fleetMiss.put(fromId, ev.substring(5));
        } else if (ev.startsWith("done:")) {
            fleetMiss.remove(fromId);
        }
        Ui u = ui;
        if (u != null) u.refresh();
    }

    @Override
    public void onFleetCommand(int fromId, String op, String arg) {
        if (fromId != controlledBy) return; // only the person this owner allowed (the hub checks it too)
        byte a = myAccess;
        RemoteControlService svc = RemoteControlService.instance;
        if ("teach".equals(op)) { // the helper turns Teach mode on or off; the steps stay on this phone
            if ("on".equals(arg)) {
                guideShots.clear();
                teaching = true;
                teacher = nameOf(fromId);
                Ui u = ui;
                if (u != null) u.toast(Lang.t("{name} is teaching: every step is saved for you as a picture guide.",
                        teacher));
            } else if (teaching) {
                teaching = false;
                Ui u = ui;
                if (u != null && !guideShots.isEmpty()) u.teachReady(teacher);
                else if (!guideShots.isEmpty()) notifyOwner(Lang.t("{name} made a guide for you. Open Kindesk to save it.",
                        teacher));
            }
            return;
        }
        if ("doctor".equals(op)) { // a read-only health check: fine even for Watch only
            if (svc != null) svc.fleetCommand(op, arg);
            return;
        }
        if (a == Room.ACCESS_VIEW) return;
        if ("type".equals(op) && a != Room.ACCESS_FULL) return;
        if (svc != null) svc.fleetCommand(op, arg);
    }

    /** On a Fleet phone that is being controlled: tell the controller what is on screen now. */
    void reportFleetState(String app, String screen, String event) {
        if (controlledBy < 0 || fleetGap <= 0) return;
        client.sendFleetState(app, screen, event);
    }

    void pointer(int targetId, byte action, float x, float y) {
        if (!accessAllows(targetId, false)) return;
        if (mirrorAll && smartMirror && controlling.size() > 1) {
            // Smart: only the phone on screen gets the finger; the others get the same button by its name
            // (it reports what was tapped), or the same scroll.
            leadId = targetId;
            if (controlling.contains(targetId)) client.sendInput(targetId, new Room.Input(action, x, y, 1));
            if (action == Room.IN_DOWN) {
                downX = x;
                downY = y;
            } else if (action == Room.IN_UP) {
                float dx = x - downX;
                float dy = y - downY;
                if (Math.abs(dy) > 0.10f && Math.abs(dy) >= Math.abs(dx)) {
                    lastFleetAction = dy < 0 ? "Scrolled down" : "Scrolled up";
                    record("scroll", dy < 0 ? "down" : "up");
                    fleetAll(targetId, "scroll", dy < 0 ? "down" : "up");
                }
            }
            return;
        }
        // code 1 = the phone I am looking at (it speeds up its pictures); 2 = a copy for the rest of the fleet
        for (int id : targets(targetId)) client.sendInput(id, new Room.Input(action, x, y, id == targetId ? 1 : 2));
    }

    /** Back, Home, Recent apps or Notifications on a controlled phone. */
    void phoneButton(int targetId, int code) {
        if (!accessAllows(targetId, code == Room.GLOBAL_NOTIFICATIONS)) return;
        for (int id : targets(targetId)) client.sendInput(id, new Room.Input(Room.IN_GLOBAL, 0, 0, code));
    }

    /** Types text into the box that has focus on a controlled phone (or a PC). */
    void typeText(int targetId, String text, boolean enter) {
        if (text == null || !accessAllows(targetId, true)) return;
        for (int id : targets(targetId)) {
            text.codePoints().limit(500).forEach(cp -> client.sendInput(id, new Room.Input(Room.IN_CHAR, 0, 0, cp)));
            if (enter) client.sendInput(id, new Room.Input(Room.IN_CHAR, 0, 0, 10));
        }
    }

    void deleteChar(int targetId) {
        if (!accessAllows(targetId, true)) return;
        for (int id : targets(targetId)) client.sendInput(id, new Room.Input(Room.IN_CHAR, 0, 0, 8));
    }

    @Override
    public void onControlReply(int targetId, boolean allowed) {
        Room.Person p = person(targetId);
        String who = p != null ? p.name : "The computer";
        askedControl.remove(targetId);
        if (allowed) controlState.remove(targetId);
        else controlState.putIfAbsent(targetId, Room.CS_REFUSED);
        boolean already = allowed && controlling.contains(targetId);
        if (allowed && !already) {
            wasHelp = true;
            Usage.count(app, "gave_help");
        }
        if (allowed) controlling.add(targetId);
        else accessTo.remove(targetId);
        Ui u = ui;
        if (u != null && already) return; // only the access level changed; onControlAccess tells them
        if (u != null) {
            u.toast(allowed ? "You can now control " + who + (p != null && p.isPhone()
                    ? ". Tap, swipe and type on its screen." : ". Tap on its screen to click.")
                    : who + " did not allow control.");
            u.refresh();
        }
    }

    @Override
    public void onInput(int fromId, Room.Input input) {
        // Only the one person the owner allowed; the hub also checks this.
        if (fromId != controlledBy) return;
        byte access = myAccess;
        if (access == Room.ACCESS_VIEW) return; // watch only
        if (access == Room.ACCESS_TAP && (input.action == Room.IN_CHAR || input.action == Room.IN_KEY_DOWN
                || input.action == Room.IN_KEY_UP
                || (input.action == Room.IN_GLOBAL && input.code == Room.GLOBAL_NOTIFICATIONS))) {
            return; // tap and swipe only: no typing, no notification shade
        }
        if (input.code == 1 && input.action != Room.IN_GLOBAL && input.action != Room.IN_CHAR) {
            fleetBoostUntil = System.currentTimeMillis() + 4000; // the controller is looking at this phone
        }
        lastInputAt = android.os.SystemClock.uptimeMillis(); // pictures go out faster while being controlled
        if (teaching && (input.action == Room.IN_DOWN || input.action == Room.IN_CLICK)) teachStep(input);
        RemoteControlService svc = RemoteControlService.instance;
        if (svc != null) svc.input(input);
        if (svc != null && !workedReported && !RemoteControlService.privateScreen
                && (input.action == Room.IN_UP || input.action == Room.IN_CLICK)) {
            workedReported = true; // a tap or swipe reached Android on this phone
            Usage.count(app, "c_worked");
        }
        // Tell the helper when taps can't work, instead of letting them tap on a phone that ignores them.
        byte now = svc == null ? Room.CS_STOPPED : RemoteControlService.privateScreen ? Room.CS_PRIVATE : Room.CS_OK;
        long t = System.currentTimeMillis();
        if (now != lastTapState || (now != Room.CS_OK && t - lastTapStateAt > 4000)) {
            if (now != Room.CS_OK || lastTapState != Room.CS_OK) client.sendControlStatus(fromId, now);
            boolean newlyStopped = now == Room.CS_STOPPED && lastTapState != Room.CS_STOPPED;
            if (newlyStopped) {
                report("c_stopped_mid");
                if (!PhoneCheck.batteryFree(app)) report("c_stop_battery");
            }
            if (now == Room.CS_PRIVATE) report("c_private");
            lastTapState = now;
            lastTapStateAt = t;
            if (newlyStopped) { // once, so it doesn't pull them out of Settings while they fix it
                Ui u = ui;
                bringToFront();
                if (u != null) u.needControlSetup(controlledByName);
            }
        }
    }

    private byte lastTapState = Room.CS_OK;
    private long lastTapStateAt;

    @Override
    public void onControlEnded(int otherId) {
        if (otherId == controlledBy) clearControlledBy(controlledByName + " stopped controlling this phone.");
        if (pendingControlFrom == otherId) pendingControlFrom = -1;
        if (controlling.remove(otherId)) {
            Ui u = ui;
            if (u != null) {
                u.toast("Remote control ended.");
                u.refresh();
            }
        }
    }

    @Override
    public void onClosed(String reason) {
        lastClosed = this;
        shutDown();
        Ui u = ui;
        if (u != null) u.closed(reason);
    }
}
