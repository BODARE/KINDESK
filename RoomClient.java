package app.kindesk;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One device's connection to a meeting room. Used by both the Android and Windows apps.
 * All callbacks arrive on a background thread.
 */
final class RoomClient {

    interface Listener {
        void onJoined(int myId);

        void onRoster(List<Room.Person> people);

        void onScreen(int fromId, byte[] jpeg);

        void onCamera(int fromId, byte[] jpeg);

        void onAudio(int fromId, byte[] pcm);

        void onControlRequest(int fromId);

        void onControlReply(int targetId, boolean allowed);

        void onInput(int fromId, Room.Input input);

        void onControlEnded(int otherId);

        void onClosed(String reason);

        // Meeting extras. The apps that do not care about them can ignore these.

        default void onChat(int fromId, int targetId, String text) {
        }

        /** The owner of {@code targetId} chose how much I may do there (Room.ACCESS_). */
        default void onControlAccess(int targetId, byte access) {
        }

        /** On a phone I let someone control: a smart Fleet command from them. */
        default void onFleetCommand(int fromId, String op, String arg) {
        }

        /** On the controller: what a phone in the Fleet shows now ({app, screen, event}). */
        default void onFleetState(int fromId, String[] state) {
        }

        /** This device joined a Kindesk Fleet: send screen pictures at most every {@code gapMs} while idle. */
        default void onFleet(int gapMs) {
        }

        default void onReaction(int fromId, int index) {
        }

        /** The host changed the room rules: see Room.F_ flags. */
        default void onRoomState(int flags) {
        }

        default void onSpeaking(java.util.Set<Integer> ids) {
        }

        /** The host muted this device or stopped its screen sharing (Room.ACT_). */
        default void onModAction(byte action) {
        }

        /** We are connected but the host has not let us in yet. */
        /** Live caption text from someone in my room; isFinal = the sentence is finished. */
        /** Webinar: how many attendees are watching (they are not in the people list). */
        default void onAttendees(int count) {
        }

        default void onCaption(int fromId, boolean isFinal, String text) {
        }

        default void onWaiting() {
        }

        /** Host and co-hosts only: who is waiting to come in. */
        default void onWaitList(List<Room.Waiting> list) {
        }

        /** The current poll, or null when none is running. */
        default void onPoll(Room.Poll poll) {
        }

        /** A pen stroke (stroke != null) or a cleared board (op == Room.WB_CLEAR). */
        default void onControlStatus(int fromId, byte state) {
        }

        default void onPointer(int fromId, int owner, byte kind, int color, short[] points) {
        }

        default void onFile(int fromId, int target, byte kind, byte[] body, int offset) {
        }

        default void onQuiz(byte[] body) {
        }

        default void onWhiteboard(int fromId, byte op, Room.Stroke stroke) {
        }
    }

    private final Listener listener;
    private volatile Socket socket;
    private volatile RelayLink relayLink;
    private volatile SecureChannel channel;
    private volatile SecureChannel.Sealer sealer;
    private volatile boolean open;
    private volatile boolean closedByMe;
    private volatile int myId = -1;
    private volatile String notice;

    private final AtomicReference<byte[]> pendingScreen = new AtomicReference<>();
    private final AtomicReference<byte[]> pendingCamera = new AtomicReference<>();
    private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(256);
    private final Semaphore wake = new Semaphore(0);

    RoomClient(Listener listener) {
        this.listener = listener;
    }

    int myId() {
        return myId;
    }

    boolean isOpen() {
        return open;
    }

    /** Connects over the same Wi-Fi in the background. Result arrives as onJoined or onClosed. */
    void connect(String host, int port, String code, String name, String kind) {
        Thread t = new Thread(() -> run(host, port, null, code, name, kind), "kindesk-room-client");
        t.setDaemon(true);
        t.start();
    }

    /** Connects through the Kindesk internet server (any network). Needs only the code. */
    void connectViaInternet(String server, String code, String name, String kind) {
        Thread t = new Thread(() -> run(null, 0, server, code, name, kind), "kindesk-room-client");
        t.setDaemon(true);
        t.start();
    }

    private void run(String host, int port, String server, String code, String name, String kind) {
        Socket s = new Socket();
        socket = s;
        boolean joined = false;
        boolean reached = false;
        String reason;
        try {
            sealer = new SecureChannel.Sealer(code);
            SecureChannel ch;
            if (server != null) {
                RelayLink link = joinWithRetry(server, code); // may wait while a sleeping server wakes up
                relayLink = link;
                reached = true;
                ch = new SecureChannel(link.in(), link.out(), sealer);
            } else {
                s.setReceiveBufferSize(512 * 1024);
                s.connect(new InetSocketAddress(host, port), 6000);
                s.setTcpNoDelay(true);
                reached = true;
                ch = new SecureChannel(s.getInputStream(), s.getOutputStream(), sealer);
            }
            channel = ch;
            open = true;
            ch.send(Room.JOIN, (Room.cleanName(name) + "\t" + kind).getBytes(StandardCharsets.UTF_8));
            startWriter();

            while (open) {
                SecureChannel.Message m = ch.receive();
                byte[] body = m.body;
                switch (m.type) {
                    case Room.WELCOME:
                        myId = Room.readInt(body);
                        joined = true;
                        listener.onJoined(myId);
                        break;
                    case Room.ROSTER:
                        listener.onRoster(Room.decodeRoster(body));
                        break;
                    case Room.SCREEN:
                        if (body.length > 4) listener.onScreen(Room.readInt(body), Room.tail(body, 4));
                        break;
                    case Room.CAMERA:
                        if (body.length > 4) listener.onCamera(Room.readInt(body), Room.tail(body, 4));
                        break;
                    case Room.AUDIO:
                        if (body.length > 4) listener.onAudio(Room.readInt(body), Room.tail(body, 4));
                        break;
                    case Room.CONTROL_REQUEST:
                        listener.onControlRequest(Room.readInt(body));
                        break;
                    case Room.CONTROL_STATUS:
                        if (body.length >= 5) listener.onControlStatus(Room.readInt(body), body[4]);
                        break;
                    case Room.CONTROL_REPLY:
                        listener.onControlReply(Room.readInt(body), Room.readFlag(body, 4));
                        if (body.length >= 6 && Room.readFlag(body, 4)) listener.onControlAccess(Room.readInt(body), body[5]);
                        break;
                    case Room.INPUT: {
                        Room.Input in = Room.decodeInput(body);
                        if (in != null) listener.onInput(Room.readInt(body), in);
                        break;
                    }
                    case Room.CONTROL_END:
                        listener.onControlEnded(Room.readInt(body));
                        break;
                    case Room.FLEET:
                        if (body.length >= 4) listener.onFleet(Room.readInt(body));
                        break;
                    case Room.FLEET_CMD:
                    case Room.FLEET_STATE: {
                        if (body.length < 4) break;
                        String text = new String(body, 4, body.length - 4, StandardCharsets.UTF_8);
                        String[] parts = text.split("\t", -1);
                        if (m.type == Room.FLEET_CMD) {
                            listener.onFleetCommand(Room.readInt(body), parts[0], parts.length > 1 ? parts[1] : "");
                        } else {
                            listener.onFleetState(Room.readInt(body), parts);
                        }
                        break;
                    }
                    case Room.NOTICE:
                        notice = new String(body, StandardCharsets.UTF_8);
                        break;
                    case Room.CHAT:
                        if (body.length > 8) {
                            ByteBuffer b = ByteBuffer.wrap(body);
                            int from = b.getInt();
                            int target = b.getInt();
                            listener.onChat(from, target, new String(body, 8, body.length - 8, StandardCharsets.UTF_8));
                        }
                        break;
                    case Room.REACTION:
                        if (body.length >= 5 && body[4] >= 0 && body[4] < Room.REACTIONS.length) {
                            listener.onReaction(Room.readInt(body), body[4]);
                        }
                        break;
                    case Room.ROOM_STATE:
                        if (body.length >= 1) listener.onRoomState((body[0] & 0xFF) | (body.length >= 2 ? (body[1] & 0xFF) << 8 : 0));
                        break;
                    case Room.SPEAKING:
                        listener.onSpeaking(Room.decodeSpeaking(body));
                        break;
                    case Room.MOD_ACTION:
                        if (body.length >= 1) listener.onModAction(body[0]);
                        break;
                    case Room.CAPTION:
                        if (body.length >= 5) {
                            listener.onCaption(Room.readInt(body), body[4] != 0,
                                    new String(body, 5, body.length - 5, StandardCharsets.UTF_8));
                        }
                        break;
                    case Room.ATTENDEES:
                        if (body.length >= 4) listener.onAttendees(Room.readInt(body));
                        break;
                    case Room.WAITING:
                        listener.onWaiting();
                        break;
                    case Room.WAIT_LIST:
                        listener.onWaitList(Room.decodeWaitList(body));
                        break;
                    case Room.POLL:
                        listener.onPoll(Room.decodePoll(body));
                        break;
                    case Room.POINTER:
                        if (body.length >= 10) {
                            java.nio.ByteBuffer pb = java.nio.ByteBuffer.wrap(body);
                            int from = pb.getInt();
                            int owner = pb.getInt();
                            byte ptKind = pb.get();
                            int color = pb.get() & 0xFF;
                            int n = Math.min(Room.MAX_POINTER_POINTS, pb.remaining() / 4);
                            short[] pts = new short[n * 2];
                            for (int i = 0; i < pts.length; i++) pts[i] = pb.getShort();
                            listener.onPointer(from, owner, ptKind, color, pts);
                        }
                        break;
                    case Room.FILE:
                        if (body.length >= 9) listener.onFile(Room.readInt(body),
                                java.nio.ByteBuffer.wrap(body, 4, 4).getInt(), body[8], body, 9);
                        break;
                    case Room.QUIZ:
                        if (body.length >= 5) listener.onQuiz(body);
                        break;
                    case Room.WHITEBOARD:
                        if (body.length >= 5) {
                            int from = Room.readInt(body);
                            byte op = body[4];
                            if (op == Room.WB_CLEAR) {
                                listener.onWhiteboard(from, op, null);
                            } else if (op == Room.WB_STROKE) {
                                Room.Stroke st = Room.decodeStroke(from, body, 5);
                                if (st != null) listener.onWhiteboard(from, op, st);
                            }
                        }
                        break;
                    default:
                        break;
                }
            }
            reason = "Left the meeting.";
        } catch (SecureChannel.WrongCodeException e) {
            reason = "Wrong room code.";
        } catch (IOException e) {
            RelayLink link = relayLink;
            String relayReason = link != null ? link.closeReason() : null;
            if (closedByMe) {
                reason = "Left the meeting.";
            } else if (notice != null) {
                reason = notice;
            } else if (relayReason != null) {
                reason = relayReason;
            } else if (joined) {
                reason = "The meeting ended or the connection was lost.";
            } else if (reached) {
                reason = "The host turned us away. Check the room code.";
            } else if (server != null) {
                String m = e.getMessage();
                reason = (m != null && !m.isEmpty() && !(e instanceof java.net.SocketTimeoutException))
                        ? m : "Could not reach the internet server. Check your internet connection and try again.";
            } else {
                reason = "Could not reach the host. Check the address and that you are on the same Wi-Fi.";
            }
        } catch (RuntimeException e) {
            reason = "Unexpected problem: " + e.getClass().getSimpleName();
        } finally {
            open = false;
            wake.release();
            try {
                s.close();
            } catch (IOException ignored) {
                // Already closed.
            }
            RelayLink link = relayLink;
            if (link != null) link.close();
        }
        listener.onClosed(reason);
    }

    /**
     * Joins through the internet server. If the host's phone is still connecting (common right after it
     * starts, while a free server wakes up, or while a family member is still opening Kindesk), tries again
     * for up to three minutes instead of failing. A full meeting or a busy server is reported at once.
     */
    private RelayLink joinWithRetry(String server, String code) throws IOException {
        long until = System.currentTimeMillis() + 180_000;
        while (true) {
            try {
                return RelayLink.join(server, code);
            } catch (IOException e) {
                String m = e.getMessage();
                boolean final_ = m != null && (m.contains("full") || m.contains("busy") || m.contains("No internet server"));
                if (final_ || closedByMe || System.currentTimeMillis() > until) throw e;
                try {
                    Thread.sleep(2500);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private void startWriter() {
        Thread t = new Thread(() -> {
            try {
                while (open) {
                    wake.tryAcquire(500, TimeUnit.MILLISECONDS);
                    wake.drainPermits();
                    drain();
                    byte[] screen = pendingScreen.getAndSet(null);
                    if (screen != null) {
                        long t0 = System.nanoTime();
                        channel.sendSealed(screen);
                        measure(screen.length, t0);
                    }
                    drain();
                    byte[] camera = pendingCamera.getAndSet(null);
                    if (camera != null) {
                        long t0 = System.nanoTime();
                        channel.sendSealed(camera);
                        measure(camera.length, t0);
                    }
                    drain();
                }
            } catch (Exception ignored) {
                // Connection closed.
            }
        }, "kindesk-room-client-writer");
        t.setDaemon(true);
        t.start();
    }

    private void drain() throws IOException {
        byte[] w;
        while ((w = queue.poll()) != null) channel.sendSealed(w);
    }

    private void enqueue(byte type, byte[] body) {
        SecureChannel.Sealer s = sealer;
        if (!open || s == null) return;
        try {
            if (queue.offer(s.seal(type, body))) wake.release();
        } catch (IOException ignored) {
            // Could not lock message.
        }
    }

    // ------------------------------------------------------------------ actions

    /** Newest picture of my screen. Older unsent pictures are replaced, never queued. */
    void sendScreen(byte[] jpeg) {
        SecureChannel.Sealer s = sealer;
        if (!open || s == null) return;
        try {
            countPicture(pendingScreen.getAndSet(s.seal(Room.SCREEN, jpeg)) != null);
            wake.release();
        } catch (IOException ignored) {
            // Could not lock picture.
        }
    }

    /** Newest picture from my camera. Older unsent pictures are replaced, never queued. */
    void sendCamera(byte[] jpeg) {
        SecureChannel.Sealer s = sealer;
        if (!open || s == null) return;
        try {
            countPicture(pendingCamera.getAndSet(s.seal(Room.CAMERA, jpeg)) != null);
            wake.release();
        } catch (IOException ignored) {
            // Could not lock picture.
        }
    }

    // How fast my pictures leave the phone: if the network can't keep up, pictures are skipped and get smaller.
    private volatile int upKbps = 2000;
    private volatile int skippedPct;
    private int pictures;
    private int skipped;

    private void measure(int bytes, long startNanos) {
        if (bytes < 6000) return;
        long us = Math.max(1, (System.nanoTime() - startNanos) / 1000);
        int kbps = (int) Math.min(20000, bytes * 8L * 1000 / us);
        upKbps = (upKbps * 3 + kbps) / 4;
    }

    private synchronized void countPicture(boolean replacedUnsent) {
        pictures++;
        if (replacedUnsent) skipped++;
        if (pictures >= 16) {
            skippedPct = (skippedPct + skipped * 100 / pictures) / 2;
            pictures = 0;
            skipped = 0;
        }
    }

    /** 0 good, 1 slow, 2 weak. */
    int netLevel() {
        int q = queue.size();
        if (upKbps < 300 || skippedPct > 60 || q > 120) return 2;
        if (upKbps < 900 || skippedPct > 30 || q > 50) return 1;
        return 0;
    }

    void sendAudio(byte[] pcm) {
        if (queue.remainingCapacity() > 64) enqueue(Room.AUDIO, pcm);
    }

    void sendState(boolean sharing, boolean micOn, boolean cameraOn) {
        enqueue(Room.STATE, new byte[]{(byte) (sharing ? 1 : 0), (byte) (micOn ? 1 : 0), (byte) (cameraOn ? 1 : 0)});
    }

    void requestControl(int targetId) {
        enqueue(Room.CONTROL_REQUEST, Room.intBytes(targetId));
    }

    /** Tells the helper where the Allow is up to on this phone (Room.CS_). */
    void sendControlStatus(int helperId, byte state) {
        enqueue(Room.CONTROL_STATUS, java.nio.ByteBuffer.allocate(5).putInt(helperId).put(state).array());
    }

    void replyControl(int requesterId, boolean allow) {
        enqueue(Room.CONTROL_REPLY, Room.intAndFlag(requesterId, allow));
    }

    /** Allow with an access level (Room.ACCESS_): watch only, tap and swipe, or full control. */
    void replyControl(int requesterId, boolean allow, byte access) {
        byte[] b = Room.intAndFlag(requesterId, allow);
        b = java.util.Arrays.copyOf(b, b.length + 1);
        b[b.length - 1] = access;
        enqueue(Room.CONTROL_REPLY, b);
    }

    void sendInput(int targetId, Room.Input input) {
        enqueue(Room.INPUT, Room.encodeInput(targetId, input));
    }

    void sendFleetCommand(int targetId, String op, String arg) {
        byte[] t = (op + "\t" + (arg == null ? "" : arg.replace('\t', ' '))).getBytes(StandardCharsets.UTF_8);
        enqueue(Room.FLEET_CMD, Room.withId(targetId, t));
    }

    void sendFleetState(String app, String screen, String event) {
        String t = clip(app) + "\t" + clip(screen) + "\t" + clip(event);
        enqueue(Room.FLEET_STATE, t.getBytes(StandardCharsets.UTF_8));
    }

    private static String clip(String s) {
        if (s == null) return "";
        s = s.replace('\t', ' ').replace('\n', ' ').trim();
        return s.length() > 80 ? s.substring(0, 80) : s;
    }

    void endControl(int otherId) {
        enqueue(Room.CONTROL_END, Room.intBytes(otherId));
    }

    // ------------------------------------------------------------------ meeting extras

    /** target -1 = everyone in the meeting, otherwise one person (private message). */
    void sendChat(int target, String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return;
        if (t.length() > Room.MAX_CHAT) t = t.substring(0, Room.MAX_CHAT);
        enqueue(Room.CHAT, Room.encodeChat(target, t));
    }

    void setHand(boolean up) {
        enqueue(Room.HAND, new byte[]{(byte) (up ? 1 : 0)});
    }

    void sendReaction(int index) {
        if (index >= 0 && index < Room.REACTIONS.length) enqueue(Room.REACTION, new byte[]{(byte) index});
    }

    /** Host and co-host commands. Anyone else's are ignored by the meeting host. */
    void hostCommand(byte cmd, int target, boolean flag) {
        enqueue(Room.HOST_CMD, Room.encodeHostCmd(cmd, target, flag, null));
    }

    void sendCaption(String text, boolean isFinal) {
        enqueue(Room.CAPTION, Room.encodeCaption(isFinal, text));
    }

    void setRecording(boolean on) {
        hostCommand(Room.HC_RECORD, 0, on);
    }

    /** Host only: webinar mode (host and panelists on stage, everyone else watches and asks questions). */
    void setWebinar(boolean on) {
        hostCommand(Room.HC_WEBINAR, 0, on);
    }

    /** Tells everyone that this host or co-host is taking meeting notes on their own device. */
    void setNotes(boolean on) {
        hostCommand(Room.HC_NOTES, 0, on);
    }

    void openBreakout(int rooms, boolean autoAssign) {
        hostCommand(Room.HC_BREAKOUT_OPEN, rooms, autoAssign);
    }

    void moveToRoom(int personId, int room) {
        enqueue(Room.HOST_CMD, Room.encodeHostCmd(Room.HC_BREAKOUT_MOVE, personId, false, Room.intBytes(room)));
    }

    void closeBreakout() {
        hostCommand(Room.HC_BREAKOUT_CLOSE, 0, false);
    }

    void broadcastToRooms(String text) {
        enqueue(Room.HOST_CMD, Room.encodeHostCmd(Room.HC_BROADCAST, 0, false,
                text.getBytes(StandardCharsets.UTF_8)));
    }

    void startPoll(String question, List<String> options) {
        try {
            enqueue(Room.HOST_CMD, Room.encodeHostCmd(Room.HC_POLL_START, 0, false,
                    Room.encodePollQuestion(question, options)));
        } catch (IOException ignored) {
            // Could not build the poll.
        }
    }

    void votePoll(int pollId, int option) {
        enqueue(Room.POLL_VOTE, java.nio.ByteBuffer.allocate(8).putInt(pollId).putInt(option).array());
    }

    void sendStroke(int color, float width, float[] points) {
        byte[] stroke = Room.encodeStroke(color, width, points);
        enqueue(Room.WHITEBOARD, java.nio.ByteBuffer.allocate(1 + stroke.length).put(Room.WB_STROKE).put(stroke).array());
    }

    /** A line or a "tap here" on someone's shared screen. Points are 0..10000 across and down. */
    void sendPointer(int owner, byte kind, int color, short[] points) {
        int n = points == null ? 0 : Math.min(Room.MAX_POINTER_POINTS, points.length / 2);
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(6 + n * 4).putInt(owner).put(kind).put((byte) color);
        for (int i = 0; i < n * 2; i++) b.putShort(points[i]);
        enqueue(Room.POINTER, b.array());
    }

    /** True while there is room to send another file piece without holding up voice and controls. */
    boolean roomForFile() {
        return open && queue.remainingCapacity() > 160;
    }

    void sendFilePart(int target, byte kind, byte[] data) {
        enqueue(Room.FILE, java.nio.ByteBuffer.allocate(5 + data.length).putInt(target).put(kind).put(data).array());
    }

    void sendQuiz(byte[] body) {
        enqueue(Room.QUIZ, body);
    }

    /** Asks the meeting for everything already drawn (when opening the whiteboard). */
    void requestBoard() {
        enqueue(Room.WHITEBOARD, new byte[]{Room.WB_SYNC});
    }

    void leave() {
        closedByMe = true;
        open = false;
        wake.release();
        Socket s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // Already closed.
            }
        }
        RelayLink link = relayLink;
        if (link != null) link.close();
    }
}
