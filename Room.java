package app.kindesk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Kindesk Meetings: the shared "language" spoken by the Android and Windows apps.
 *
 * One device hosts a room (the hub). Everyone else connects to it. Every message is
 * locked with the room code (see {@link SecureChannel}), so only room members can
 * read screens, voices or control commands.
 */
final class Room {

    private Room() {
    }

    static final int PORT = 47810;
    /** People in a normal meeting; a webinar takes up to MAX_WEBINAR (the server copies pictures to everyone). */
    static final int MAX_PEOPLE = 300;
    static final int MAX_WEBINAR = 1000;
    /** Above this many people, the people list is sent at most every ROSTER_EVERY_MS. */
    static final int ROSTER_BATCH_FROM = 20;
    static final int ROSTER_EVERY_MS = 700;

    // Message types (v0.2 one-to-one sharing uses 1–3; meetings use 10+).
    static final byte JOIN = 10;            // client -> hub: "name \t kind"
    static final byte WELCOME = 11;         // hub -> client: int yourId
    static final byte ROSTER = 12;          // hub -> all: everyone in the room
    static final byte SCREEN = 13;          // client -> hub: jpeg | hub -> client: int from + jpeg
    static final byte AUDIO = 14;           // client -> hub: pcm  | hub -> client: int from + pcm
    static final byte CONTROL_REQUEST = 15; // client -> hub: int target | hub -> target: int requester
    static final byte CONTROL_REPLY = 16;   // target -> hub: int requester + ok | hub -> requester: int target + ok
    static final byte INPUT = 17;           // controller -> hub: int target + event | hub -> target: int from + event
    static final byte CONTROL_END = 18;     // either side -> hub: int other | hub -> other: int who
    static final byte STATE = 19;           // client -> hub: sharing + micOn
    static final byte NOTICE = 20;          // hub -> client: short text (e.g. room full)
    static final byte CAMERA = 21;          // client -> hub: jpeg | hub -> client: int from + jpeg
    static final byte CHAT = 22;            // client -> hub: int target (-1 = everyone) + text | hub -> client: int from + int target + text
    static final byte HAND = 23;            // client -> hub: raised flag
    static final byte REACTION = 24;        // client -> hub: one byte | hub -> everyone: int from + one byte
    static final byte HOST_CMD = 25;        // host or co-host -> hub: see encodeHostCmd
    static final byte ROOM_STATE = 26;      // hub -> everyone: one byte of F_ flags
    static final byte SPEAKING = 27;        // hub -> everyone: who is talking right now
    static final byte MOD_ACTION = 28;      // hub -> one member: ACT_ (the host muted you, stopped your sharing)
    static final byte WAITING = 29;         // hub -> one member: you are in the waiting room
    static final byte WAIT_LIST = 30;       // hub -> host and co-hosts: people waiting to come in
    static final byte POLL = 31;            // hub -> everyone: the current poll and its counts
    static final byte POLL_VOTE = 32;       // client -> hub: poll id + option number
    static final byte WHITEBOARD = 33;      // client -> hub | hub -> everyone: see the WB_ codes
    static final byte CAPTION = 34;         // client -> hub: final flag + text | hub -> same room: int from + final flag + text
    static final byte ATTENDEES = 35;       // hub -> everyone (webinar): int number of attendees who only watch
    // How much a helper may do, chosen by the owner when they tap Allow (sent after the CONTROL_REPLY flag).
    static final byte ACCESS_VIEW = 0;      // watch only
    static final byte ACCESS_TAP = 1;       // tap, swipe and Back/Home/Apps, no typing
    static final byte ACCESS_FULL = 2;      // everything, including typing (never into password boxes)

    static final byte FLEET = 36;
    // Kindesk Fleet, smart mode (works on phones of different models):
    static final byte FLEET_CMD = 37;       // controller -> phone it controls: int target + UTF-8 "op\targ"
                                            //   (click a button by its name, scroll, open a link or app, type)
    static final byte POINTER = 39;         // client -> hub: int screen owner + PT_ kind + colour + points | hub -> room: int from + same
    static final byte FILE = 40;            // client -> hub: int target (-1 all) + FL_ kind + data | hub -> receivers: int from + same
    static final byte QUIZ = 41;            // class quiz: see QZ_ codes
    static final byte PT_STROKE = 0;        // points: short x, short y (0..10000 of the screen)
    static final byte PT_TAP = 1;           // one point: "tap here"
    static final byte PT_CLEAR = 2;
    static final int MAX_POINTER_POINTS = 240;
    static final byte FL_OFFER = 0;         // int file id + long size + UTF-8 "name\tmime"
    static final byte FL_CHUNK = 1;         // int file id + int offset + bytes
    static final byte FL_DONE = 2;          // int file id
    static final byte FL_CANCEL = 3;        // int file id
    static final int FILE_CHUNK = 32 * 1024;
    static final long MAX_FILE = 25L * 1024 * 1024;
    static final byte QZ_START = 0;         // host -> hub -> all: int id + seconds + UTF-8 "question\topt1\topt2.."
    static final byte QZ_ANSWER = 1;        // member -> hub: int id + option | hub -> mods: int id + int answered
    static final byte QZ_END = 2;           // host -> hub: int id + correct option
    static final byte QZ_RESULT = 3;        // hub -> all: int id + correct + n + n ints (counts) + UTF-8 "name\tpoints\n.."
    static final byte FLEET_STATE = 38;
    static final byte CONTROL_STATUS = 42;  // helped phone -> helper: int target + CS_ state | hub -> helper: int from + state
    static final byte CS_CHOOSING = 1;      // the Allow window is open on their phone
    static final byte CS_SETUP = 2;         // they are switching on Kindesk remote help in Settings
    static final byte CS_SHARING = 3;       // they tapped Share and allow: Android's "Start now" is on screen
    static final byte CS_CALL = 4;          // they are on a phone call: Allow works after the call
    static final byte CS_NO_SHARE = 5;      // they did not start screen sharing
    static final byte CS_REFUSED = 6;       // they tapped Don't allow (helper's own note)
    static final byte CS_AWAY = 7;
    static final byte CS_STOPPED = 8;       // allowed, but their phone stopped Kindesk remote help: taps can't reach it
    static final byte CS_PRIVATE = 9;       // a banking, UPI or password screen is open: taps are paused
    static final byte CS_SECURE = 11;       // a computer shows a Windows/macOS security screen (UAC, lock, password)
    static final byte CS_OK = 10;           // taps are reaching their phone again          // Kindesk is closed on their phone: a notification asks them to open it     // phone -> controllers: UTF-8 "app\tscreen\tevent" (what it shows now)           // hub -> member (Kindesk Fleet): int slowest screen gap in ms, to save data

    // Host commands (HOST_CMD). Co-hosts may use all of them except HC_COHOST.
    static final byte HC_MUTE = 1;          // target
    static final byte HC_MUTE_ALL = 2;
    static final byte HC_REMOVE = 3;        // target
    static final byte HC_LOCK = 4;          // flag: nobody new can join
    static final byte HC_CHAT_LOCK = 5;     // flag: only host and co-hosts can chat
    static final byte HC_SHARE_LOCK = 6;    // flag: only host and co-hosts can share or draw
    static final byte HC_WAITING = 7;       // flag: new people wait for approval
    static final byte HC_COHOST = 8;        // target + flag (host only)
    static final byte HC_STOP_SHARE = 9;    // target
    static final byte HC_ADMIT = 10;        // target
    static final byte HC_DENY = 11;         // target
    static final byte HC_ADMIT_ALL = 12;
    static final byte HC_POLL_START = 13;   // payload: question + options
    static final byte HC_POLL_END = 14;
    static final byte HC_LOWER_HANDS = 15;
    static final byte HC_WB_CLEAR = 16;
    static final byte HC_RECORD = 17;          // flag: the host or a co-host is recording (everyone is told)
    static final byte HC_BREAKOUT_OPEN = 18;   // target = number of rooms (2..10); flag = assign everyone automatically
    static final byte HC_BREAKOUT_MOVE = 19;   // target person + payload int room (0 = main room)
    static final byte HC_BREAKOUT_CLOSE = 20;  // everyone back to the main room
    static final byte HC_BROADCAST = 21;       // payload: text sent to every room
    static final byte HC_WEBINAR = 22;         // flag: webinar mode (host only): only the host and panelists speak and share
    static final byte HC_NOTES = 23;           // flag: a host or co-host is taking meeting notes on their device (everyone is told)

    /** Chat target for a host message to all breakout rooms. */
    static final int CHAT_BROADCAST = -2;
    static final int MAX_BREAKOUT_ROOMS = 10;
    static final int MAX_CAPTION = 300;

    static final int F_LOCKED = 1;
    static final int F_CHAT_LOCKED = 2;
    static final int F_SHARE_LOCKED = 4;
    static final int F_WAITING_ROOM = 8;
    static final int F_RECORDING = 16;
    static final int F_BREAKOUT = 32;
    static final int F_WEBINAR = 64;
    static final int F_NOTES = 128;

    /** ROOM_STATE arrives as flags plus (number of breakout rooms << 8). */
    static int breakoutCount(int state) {
        return (state >> 8) & 0xFF;
    }

    static final byte ACT_MUTE = 1;
    static final byte ACT_STOP_SHARE = 2;
    static final byte ACT_CAMERA_OFF = 3;

    static final byte WB_STROKE = 1;
    static final byte WB_CLEAR = 2;
    static final byte WB_SYNC = 3;          // "send me what is already drawn"

    /** Reaction pictures, by number. */
    static final String[] REACTIONS = {"\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDC4F", "\uD83C\uDF89"};
    static final String[] REACTION_NAMES = {"thumbs up", "heart", "laughing", "surprised", "clapping", "celebrating"};
    static final int MAX_CHAT = 500;
    static final int MAX_POLL_OPTIONS = 6;

    /** Screen and camera pictures share one "newest only" slot per person; this separates them. */
    static final int CAMERA_KEY = 0x40000000;

    /**
     * The Kindesk internet server everyone uses by default, so nobody has to type an address.
     * (Can still be changed in the app's Settings.)
     */
    static final String DEFAULT_SERVER = "https://kindesk.onrender.com";

    /** Where people download the Kindesk apps (newest build on GitHub Releases). */
    static final String DOWNLOAD_URL = "https://github.com/BODARE/KINDESK/releases/latest";

    static final String KIND_ANDROID = "android";
    static final String KIND_WINDOWS = "windows";
    static final String KIND_WEB = "web";

    // Voice: 16 kHz, 16-bit, mono, 20 ms packets.
    static final int SAMPLE_RATE = 16000;
    static final int FRAME_SAMPLES = 320;
    static final int FRAME_BYTES = FRAME_SAMPLES * 2;

    // Remote-control actions.
    static final byte IN_MOVE = 1;
    static final byte IN_DOWN = 2;
    static final byte IN_UP = 3;
    static final byte IN_KEY_DOWN = 4;
    static final byte IN_KEY_UP = 5;
    static final byte IN_WHEEL = 6;
    static final byte IN_CLICK = 7;
    /** Phone buttons: code = GLOBAL_BACK, GLOBAL_HOME, GLOBAL_RECENTS, GLOBAL_NOTIFICATIONS. */
    static final byte IN_GLOBAL = 8;
    /** Type one character into the focused text box: code = the character (8 = delete, 10 = enter). */
    static final byte IN_CHAR = 9;
    static final int GLOBAL_BACK = 1;
    static final int GLOBAL_HOME = 2;
    static final int GLOBAL_RECENTS = 3;
    static final int GLOBAL_NOTIFICATIONS = 4;

    /** One person in the room. */
    static final class Person {
        final int id;
        final String name;
        final String kind;
        final boolean sharing;
        final boolean micOn;
        final boolean cameraOn;
        final boolean host;
        final boolean cohost;
        final boolean hand;
        /** Breakout room number; 0 = the main room. */
        final int room;

        Person(int id, String name, String kind, boolean sharing, boolean micOn, boolean cameraOn,
               boolean host, boolean cohost, boolean hand) {
            this(id, name, kind, sharing, micOn, cameraOn, host, cohost, hand, 0);
        }

        Person(int id, String name, String kind, boolean sharing, boolean micOn, boolean cameraOn,
               boolean host, boolean cohost, boolean hand, int room) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.sharing = sharing;
            this.micOn = micOn;
            this.cameraOn = cameraOn;
            this.host = host;
            this.cohost = cohost;
            this.hand = hand;
            this.room = room;
        }

        /** The host and co-hosts can run the meeting. */
        boolean isMod() {
            return host || cohost;
        }

        String role() {
            return host ? "Host" : cohost ? "Co-host" : "";
        }

        /** A shared Windows screen, or a shared Android phone whose owner allows control (they still click Allow). */
        boolean canBeControlled() {
            return (KIND_WINDOWS.equals(kind) || KIND_ANDROID.equals(kind)) && sharing;
        }

        boolean isPhone() {
            return KIND_ANDROID.equals(kind);
        }
    }

    /** A remote mouse/keyboard action. x and y are 0..1 across the shared screen. */
    static final class Input {
        final byte action;
        final float x;
        final float y;
        final int code;

        Input(byte action, float x, float y, int code) {
            this.action = action;
            this.x = x;
            this.y = y;
            this.code = code;
        }
    }

    // ------------------------------------------------------------------ encoding helpers

    static byte[] intBytes(int v) {
        return ByteBuffer.allocate(4).putInt(v).array();
    }

    static byte[] intAndFlag(int v, boolean flag) {
        return ByteBuffer.allocate(5).putInt(v).put((byte) (flag ? 1 : 0)).array();
    }

    static int readInt(byte[] body) {
        return ByteBuffer.wrap(body, 0, 4).getInt();
    }

    static boolean readFlag(byte[] body, int offset) {
        return body.length > offset && body[offset] != 0;
    }

    /** Puts a 4-byte person id in front of a payload. */
    static byte[] withId(int id, byte[] payload) {
        return withId(id, payload, 0, payload.length);
    }

    static byte[] withId(int id, byte[] payload, int offset, int length) {
        ByteBuffer b = ByteBuffer.allocate(4 + length);
        b.putInt(id);
        b.put(payload, offset, length);
        return b.array();
    }

    static byte[] tail(byte[] body, int from) {
        byte[] out = new byte[Math.max(0, body.length - from)];
        System.arraycopy(body, from, out, 0, out.length);
        return out;
    }

    static byte[] encodeInput(int targetOrSource, Input in) {
        return ByteBuffer.allocate(17)
                .putInt(targetOrSource)
                .put(in.action)
                .putFloat(in.x)
                .putFloat(in.y)
                .putInt(in.code)
                .array();
    }

    /** Reads an input event that comes after the 4-byte id. */
    static Input decodeInput(byte[] body) {
        if (body.length < 17) return null;
        ByteBuffer b = ByteBuffer.wrap(body);
        b.getInt();
        byte action = b.get();
        float x = b.getFloat();
        float y = b.getFloat();
        int code = b.getInt();
        if (Float.isNaN(x) || Float.isNaN(y)) return null;
        return new Input(action, clamp01(x), clamp01(y), code);
    }

    static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    static byte[] encodeRoster(List<Person> people) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(people.size());
        for (Person p : people) {
            out.writeInt(p.id);
            out.writeUTF(p.name);
            out.writeUTF(p.kind);
            out.writeBoolean(p.sharing);
            out.writeBoolean(p.micOn);
            out.writeBoolean(p.cameraOn);
            out.writeBoolean(p.host);
            out.writeBoolean(p.cohost);
            out.writeBoolean(p.hand);
            out.writeByte(p.room);
        }
        out.flush();
        return bytes.toByteArray();
    }

    static List<Person> decodeRoster(byte[] body) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        int n = in.readInt();
        if (n < 0 || n > 1000) throw new IOException("Bad roster");
        List<Person> people = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int id = in.readInt();
            String name = in.readUTF();
            String kind = in.readUTF();
            boolean sharing = in.readBoolean();
            boolean mic = in.readBoolean();
            boolean camera = in.readBoolean();
            boolean host = in.readBoolean();
            boolean cohost = in.readBoolean();
            boolean hand = in.readBoolean();
            int room = in.readUnsignedByte();
            people.add(new Person(id, name, kind, sharing, mic, camera, host, cohost, hand, room));
        }
        return people;
    }

    // ------------------------------------------------------------------ chat, host commands, polls, whiteboard

    static byte[] encodeChat(int target, String text) {
        byte[] t = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ByteBuffer.allocate(4 + t.length).putInt(target).put(t).array();
    }

    static byte[] encodeCaption(boolean isFinal, String text) {
        String t = text == null ? "" : text.trim();
        if (t.length() > MAX_CAPTION) t = t.substring(t.length() - MAX_CAPTION);
        byte[] p = t.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ByteBuffer.allocate(1 + p.length).put((byte) (isFinal ? 1 : 0)).put(p).array();
    }

    static byte[] encodeHostCmd(byte cmd, int target, boolean flag, byte[] payload) {
        byte[] p = payload == null ? new byte[0] : payload;
        return ByteBuffer.allocate(6 + p.length).put(cmd).putInt(target).put((byte) (flag ? 1 : 0)).put(p).array();
    }

    /** A poll the host started. counts are filled in by the hub. */
    static final class Poll {
        final int id;
        final boolean open;
        final String question;
        final String[] options;
        final int[] counts;

        Poll(int id, boolean open, String question, String[] options, int[] counts) {
            this.id = id;
            this.open = open;
            this.question = question;
            this.options = options;
            this.counts = counts;
        }

        int total() {
            int t = 0;
            for (int c : counts) t += c;
            return t;
        }
    }

    static byte[] encodePoll(Poll p) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(p == null ? 0 : p.id);
        if (p != null) {
            out.writeBoolean(p.open);
            out.writeUTF(p.question);
            out.writeInt(p.options.length);
            for (int i = 0; i < p.options.length; i++) {
                out.writeUTF(p.options[i]);
                out.writeInt(p.counts[i]);
            }
        }
        out.flush();
        return bytes.toByteArray();
    }

    /** Returns null when no poll is running. */
    static Poll decodePoll(byte[] body) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        int id = in.readInt();
        if (id == 0) return null;
        boolean open = in.readBoolean();
        String q = in.readUTF();
        int n = in.readInt();
        if (n < 1 || n > MAX_POLL_OPTIONS) throw new IOException("Bad poll");
        String[] options = new String[n];
        int[] counts = new int[n];
        for (int i = 0; i < n; i++) {
            options[i] = in.readUTF();
            counts[i] = in.readInt();
        }
        return new Poll(id, open, q, options, counts);
    }

    /** The question and options the host typed, as the payload of HC_POLL_START. */
    static byte[] encodePollQuestion(String question, List<String> options) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeUTF(question);
        out.writeInt(options.size());
        for (String o : options) out.writeUTF(o);
        out.flush();
        return bytes.toByteArray();
    }

    static byte[] encodeSpeaking(List<Integer> ids) {
        ByteBuffer b = ByteBuffer.allocate(4 + 4 * ids.size());
        b.putInt(ids.size());
        for (int id : ids) b.putInt(id);
        return b.array();
    }

    static java.util.Set<Integer> decodeSpeaking(byte[] body) {
        java.util.Set<Integer> set = new java.util.HashSet<>();
        if (body.length < 4) return set;
        ByteBuffer b = ByteBuffer.wrap(body);
        int n = Math.min(b.getInt(), (body.length - 4) / 4);
        for (int i = 0; i < n; i++) set.add(b.getInt());
        return set;
    }

    /** People waiting to be let in: ids and names. */
    static final class Waiting {
        final int id;
        final String name;

        Waiting(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    static byte[] encodeWaitList(List<Waiting> list) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(list.size());
        for (Waiting w : list) {
            out.writeInt(w.id);
            out.writeUTF(w.name);
        }
        out.flush();
        return bytes.toByteArray();
    }

    static List<Waiting> decodeWaitList(byte[] body) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        int n = in.readInt();
        if (n < 0 || n > 1000) throw new IOException("Bad list");
        List<Waiting> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(new Waiting(in.readInt(), in.readUTF()));
        return list;
    }

    /** One pen stroke on the whiteboard. Points are 0..1 across the board: x0, y0, x1, y1, … */
    static final class Stroke {
        final int from;
        final int color;
        final float width;
        final float[] points;

        Stroke(int from, int color, float width, float[] points) {
            this.from = from;
            this.color = color;
            this.width = width;
            this.points = points;
        }
    }

    static final int MAX_STROKE_POINTS = 400;

    /** WB_STROKE body (without the leading op byte). */
    static byte[] encodeStroke(int color, float width, float[] points) {
        int n = Math.min(points.length / 2, MAX_STROKE_POINTS);
        ByteBuffer b = ByteBuffer.allocate(12 + n * 8);
        b.putInt(color).putFloat(width).putInt(n);
        for (int i = 0; i < n * 2; i++) b.putFloat(points[i]);
        return b.array();
    }

    /** Reads a stroke from body starting at offset; null if it is damaged. */
    static Stroke decodeStroke(int from, byte[] body, int offset) {
        if (body.length < offset + 12) return null;
        ByteBuffer b = ByteBuffer.wrap(body, offset, body.length - offset);
        int color = b.getInt();
        float width = b.getFloat();
        int n = b.getInt();
        if (n < 1 || n > MAX_STROKE_POINTS || b.remaining() < n * 8 || Float.isNaN(width)) return null;
        float[] pts = new float[n * 2];
        for (int i = 0; i < pts.length; i++) pts[i] = clamp01(b.getFloat());
        return new Stroke(from, color | 0xFF000000, Math.max(0.001f, Math.min(0.05f, width)), pts);
    }

    // ------------------------------------------------------------------ meeting codes and links

    private static final java.util.regex.Pattern CODE_PATTERN =
            java.util.regex.Pattern.compile("(?i)(?<![A-Z0-9])([A-HJKMNP-Z2-9]{5})-?([A-HJKMNP-Z2-9]{5})(?![A-Z0-9])");

    /**
     * Finds the meeting code in whatever the person typed or pasted: "K7PQM-4XWRT", "k7pqm4xwrt",
     * or a whole invite link. Returns "K7PQM-4XWRT", or null if there is no code.
     */
    static String findCode(String text) {
        if (text == null) return null;
        String t = text.trim();
        int hash = t.indexOf('#');
        if (hash >= 0) t = t.substring(hash + 1) + " " + t.substring(0, hash); // look after # first
        int q = t.toLowerCase(java.util.Locale.ROOT).indexOf("code=");
        if (q >= 0) t = t.substring(q + 5) + " " + t;
        java.util.regex.Matcher m = CODE_PATTERN.matcher(t);
        if (!m.find()) return null;
        return (m.group(1) + "-" + m.group(2)).toUpperCase(java.util.Locale.ROOT);
    }

    /** If the pasted text is an invite link, the server it points to (e.g. "https://x.onrender.com"); else null. */
    static String findServer(String text) {
        if (text == null) return null;
        String t = text.trim();
        try {
            if (t.toLowerCase(java.util.Locale.ROOT).startsWith("kindesk://")) {
                java.net.URI u = java.net.URI.create(t);
                String q = u.getRawQuery();
                if (q == null) return null;
                for (String part : q.split("&")) {
                    if (part.startsWith("server=")) {
                        String host = java.net.URLDecoder.decode(part.substring(7), "UTF-8").trim();
                        if (host.matches("[A-Za-z0-9.-]+(:[0-9]+)?")) return "https://" + host;
                    }
                }
                return null;
            }
            int start = t.indexOf("https://");
            if (start < 0) return null;
            java.net.URI u = java.net.URI.create(t.substring(start).split("\\s")[0]);
            if (u.getHost() == null || u.getPath() == null || !u.getPath().startsWith("/join")) return null;
            return "https://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        } catch (Exception e) {
            return null;
        }
    }

    /** "https://x.onrender.com" -> "x.onrender.com" (no scheme, no path). */
    static String serverHost(String server) {
        String s = server == null ? "" : server.trim();
        s = s.replaceFirst("(?i)^(https?|wss?)://", "");
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        return s;
    }

    /**
     * The link to share. The code is after "#", which browsers never send to the server,
     * so even the invite page cannot learn the code.
     */
    static String inviteLink(String server, String code) {
        return "https://" + serverHost(server) + "/join#" + code;
    }

    static String inviteText(String server, String code) {
        return "Join my Kindesk meeting:\n" + inviteLink(server, code)
                + "\nNo app? Join in your browser: https://" + serverHost(server) + "/web#" + code
                + "\nOr open Kindesk, tap Join and type the code: " + code;
    }

    /** Keeps names short and printable. */
    static String cleanName(String name) {
        if (name == null) return "Guest";
        String s = name.replaceAll("[\\t\\r\\n]", " ").trim();
        if (s.isEmpty()) s = "Guest";
        if (s.length() > 30) s = s.substring(0, 30);
        return s;
    }

    /** Loudness of a 16-bit little-endian PCM packet (0..32767). */
    static int loudness(byte[] pcm, int length) {
        long sum = 0;
        int samples = length / 2;
        if (samples == 0) return 0;
        for (int i = 0; i + 1 < length; i += 2) {
            int s = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
            sum += (long) s * s;
        }
        return (int) Math.sqrt(sum / (double) samples);
    }
}
