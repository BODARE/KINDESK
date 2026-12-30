package app.kindesk;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The meeting room host. Runs on whichever device clicks "Host a meeting".
 * Passes screens, cameras, voices and control commands between room members.
 *
 * Members can arrive two ways:
 * - directly over the same Wi-Fi (TCP), or
 * - through the Kindesk internet server ({@link RelayLink}), from any network.
 *
 * Rules it enforces:
 * - Only devices that know the room code can join (every message is locked with it).
 * - Remote control commands reach a computer ONLY after that computer's owner clicked Allow,
 *   and only from the one person they allowed.
 * - A slow device never slows down the others: old pictures are skipped, not queued.
 */
final class RoomHub implements RelayLink.HostListener {

    interface RelayStatus {
        void onRelayClosed(String reason);

        /** Connected (again) to the internet server: people can join. */
        default void onRelayReady() {
        }
    }

    private final String code;
    private final SecureChannel.Sealer sealer;
    private final Map<Integer, Member> members = new ConcurrentHashMap<>();
    /**
     * Kindesk Fleet: one person controls many phones. Each phone's screen goes only to the host and co-hosts
     * (not to every other phone), and phones send fewer pictures, so 100 phones do not flood the network.
     */
    private volatile boolean fleet;

    void startAsFleet() {
        fleet = true;
    }

    boolean isFleet() {
        return fleet;
    }

    /** Slowest picture gap a fleet phone uses while nobody is tapping on it. */
    static final int FLEET_GAP_MS = 2000;

    /** Who is allowed to control whom: target id -> controller id. */
    private final Map<Integer, Integer> controlGrants = new ConcurrentHashMap<>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    /** People who are waiting for the host to let them in (not yet part of the meeting). */
    private final Map<Integer, Member> waiting = new ConcurrentHashMap<>();
    /** The host is the person on the device that runs this hub: the one who joins from this very device. */
    private final AtomicInteger hostId = new AtomicInteger(-1);
    private volatile int roomFlags;
    /** Number of open breakout rooms (0 = none). Members have a room number; 0 is the main room. */
    private volatile int breakoutCount;
    private volatile Room.Poll poll;
    private final Map<Integer, Integer> pollVotes = new ConcurrentHashMap<>();
    private int pollSeq;
    private final LinkedList<Room.Stroke> board = new LinkedList<>();
    private static final int MAX_BOARD_STROKES = 2000;
    private static final int SPEAKING_LOUDNESS = 300;
    private static final long SPEAKING_MS = 600;
    private volatile Set<Integer> lastSpeaking = new HashSet<>();
    private volatile boolean running;
    private volatile ServerSocket server;

    private volatile RelayLink relay;
    private volatile RelayStatus relayStatus;
    private final Map<Integer, BlockingQueue<byte[]>> relayInboxes = new ConcurrentHashMap<>();

    RoomHub(String code) throws IOException {
        this.code = code;
        this.sealer = new SecureChannel.Sealer(code);
    }

    void start(int port) throws IOException {
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(port), 128);
        server = ss;
        running = true;
        Thread t = new Thread(() -> {
            while (running) {
                try {
                    Socket s = ss.accept();
                    Thread h = new Thread(() -> serveSocket(s), "kindesk-room-member");
                    h.setDaemon(true);
                    h.start();
                } catch (IOException e) {
                    if (!running) return;
                }
            }
        }, "kindesk-room-hub");
        t.setDaemon(true);
        t.start();
        Thread tick = new Thread(() -> {
            while (running) {
                sleepQuietly(250);
                try {
                    tickSpeaking();
                } catch (RuntimeException ignored) {
                    // Try again on the next beat.
                }
            }
        }, "kindesk-room-tick");
        tick.setDaemon(true);
        tick.start();
    }

    /**
     * Also lets people join through the internet server. Blocks while connecting
     * (up to about a minute if the server is waking up), so call it off the main thread.
     */
    void openToInternet(String server, RelayStatus status) throws IOException {
        relayStatus = status;
        relay = RelayLink.host(server, code, this);
    }

    /**
     * Like {@link #openToInternet} but never gives up while this room is running: if the server is asleep,
     * the phone changes network, or the connection drops, it connects again by itself. Does not block.
     */
    void keepOpenToInternet(String server, RelayStatus status) {
        relayStatus = status;
        Thread t = new Thread(() -> {
            long wait = 2_000;
            while (running) {
                try {
                    RelayLink r = RelayLink.host(server, code, this);
                    if (!running) {
                        r.close();
                        return;
                    }
                    lastRelayReason = null;
                    relay = r;
                    wait = 2_000;
                    status.onRelayReady();
                    while (running && r.isOpen()) Thread.sleep(1_000);
                    String why = lastRelayReason;
                    if (why != null && why.startsWith("This code was opened again")) return; // the newer one stays
                } catch (InterruptedException e) {
                    return;
                } catch (IOException | RuntimeException e) {
                    if (running) status.onRelayClosed(e.getMessage() == null ? "No internet" : e.getMessage());
                }
                if (!running) return;
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    return;
                }
                wait = Math.min(wait * 2, 15_000);
            }
        }, "kindesk-room-internet");
        t.setDaemon(true);
        t.start();
    }

    boolean isOpenToInternet() {
        RelayLink r = relay;
        return r != null && r.isOpen();
    }

    int peopleCount() {
        return members.size();
    }

    /** Said to everyone when the host ends on purpose, so their apps do not try to reconnect. */
    static final String ENDED_BY_HOST = "The meeting was ended by the host.";

    void stop() {
        boolean wasRunning = running;
        running = false;
        if (wasRunning && !members.isEmpty()) {
            try {
                byte[] bye = sealer.seal(Room.NOTICE, ENDED_BY_HOST.getBytes(StandardCharsets.UTF_8));
                for (Member m : members.values()) m.send(bye);
                Thread.sleep(250); // let the goodbye leave before the connections close
            } catch (IOException ignored) {
                // Nothing to say goodbye with.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        ServerSocket ss = server;
        if (ss != null) {
            try {
                ss.close();
            } catch (IOException ignored) {
                // Already closed.
            }
        }
        for (Member m : members.values()) m.close();
        for (Member m : waiting.values()) m.close();
        members.clear();
        waiting.clear();
        controlGrants.clear();
        RelayLink r = relay;
        relay = null;
        if (r != null) r.close();
    }

    // ------------------------------------------------------------------ internet members

    @Override
    public void onMemberOpen(int stream) {
        BlockingQueue<byte[]> inbox = new LinkedBlockingQueue<>();
        relayInboxes.put(stream, inbox);
        RelayLink r = relay;
        if (r == null) return;
        InputStream in = new RelayLink.QueueInputStream(inbox);
        OutputStream out = new RelayLink.FlushingOutputStream(data -> r.sendTo(stream, data));
        Thread h = new Thread(() -> serve(in, out, stream, () -> {
            BlockingQueue<byte[]> q = relayInboxes.remove(stream);
            if (q != null) q.offer(new byte[0]);
            RelayLink rl = relay;
            if (rl != null) rl.kick(stream);
        }), "kindesk-room-internet-member");
        h.setDaemon(true);
        h.start();
    }

    @Override
    public void onMemberData(int stream, byte[] data) {
        BlockingQueue<byte[]> q = relayInboxes.get(stream);
        if (q != null && data.length > 0) q.offer(data);
    }

    @Override
    public void onMemberClose(int stream) {
        BlockingQueue<byte[]> q = relayInboxes.remove(stream);
        if (q != null) q.offer(new byte[0]); // ends that member's stream
    }

    private volatile String lastRelayReason;

    @Override
    public void onRelayClosed(String reason) {
        lastRelayReason = reason;
        for (BlockingQueue<byte[]> q : relayInboxes.values()) q.offer(new byte[0]);
        relayInboxes.clear();
        RelayStatus s = relayStatus;
        if (running && s != null) s.onRelayClosed(reason);
    }

    // ------------------------------------------------------------------ one member

    private final class Member {
        final int id;
        final String name;
        final String kind;
        final SecureChannel channel;
        final int relayStream;        // 0 = on the same Wi-Fi; >0 = through the internet server
        final Runnable closer;
        volatile boolean sharing;
        volatile boolean micOn;
        volatile boolean cameraOn;
        volatile boolean open = true;
        volatile boolean host;
        volatile boolean cohost;
        volatile boolean hand;
        volatile int room;
        volatile boolean waiting;
        volatile long lastLoud;
        private double chatTokens = 5;
        private long chatRefill = System.currentTimeMillis();

        /** Up to 5 messages at once, then about 2 per second. */
        synchronized boolean allowChat() {
            long now = System.currentTimeMillis();
            chatTokens = Math.min(5, chatTokens + (now - chatRefill) / 500.0);
            chatRefill = now;
            if (chatTokens < 1) return false;
            chatTokens -= 1;
            return true;
        }
        volatile long lastReaction;

        /** Latest picture from each other member (screen and camera); older ones are skipped. */
        final Map<Integer, byte[]> pendingPictures = new ConcurrentHashMap<>();
        final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(256);
        final Semaphore wake = new Semaphore(0);

        Member(int id, String name, String kind, SecureChannel channel, int relayStream, Runnable closer) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.channel = channel;
            this.relayStream = relayStream;
            this.closer = closer;
        }

        boolean viaInternet() {
            return relayStream > 0;
        }

        void send(byte[] wire) {
            if (!open) return;
            if (viaInternet()) {
                RelayLink r = relay;
                if (r != null) r.sendTo(relayStream, wire);
                return;
            }
            if (queue.offer(wire)) wake.release();
        }

        /** Voice is dropped first when a device falls behind, so control messages still get through. */
        void sendVoice(byte[] wire) {
            if (open && queue.remainingCapacity() > 64 && queue.offer(wire)) wake.release();
        }

        void sendPicture(int key, byte[] wire) {
            if (!open) return;
            pendingPictures.put(key, wire);
            wake.release();
        }

        void startWriter() {
            if (viaInternet()) return; // the internet server does the sending for these members
            Thread t = new Thread(() -> {
                try {
                    while (open) {
                        wake.tryAcquire(500, TimeUnit.MILLISECONDS);
                        wake.drainPermits();
                        drainQueue();
                        Iterator<Integer> it = pendingPictures.keySet().iterator();
                        while (it.hasNext()) {
                            byte[] frame = pendingPictures.remove(it.next());
                            if (frame != null) channel.sendSealed(frame);
                            drainQueue(); // keep voice smooth between big pictures
                        }
                    }
                } catch (Exception ignored) {
                    // Connection closed.
                } finally {
                    close();
                }
            }, "kindesk-room-writer");
            t.setDaemon(true);
            t.start();
        }

        private void drainQueue() throws IOException {
            byte[] w;
            while ((w = queue.poll()) != null) channel.sendSealed(w);
        }

        void close() {
            if (!open) return;
            open = false;
            wake.release();
            closer.run();
        }

        Room.Person toPerson() {
            return new Room.Person(id, name, kind, sharing, micOn, cameraOn, host, cohost, hand, room);
        }
    }

    // ------------------------------------------------------------------ serving

    private void serveSocket(Socket socket) {
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(15000);
            serve(socket.getInputStream(), socket.getOutputStream(), 0, () -> {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // Already closed.
                }
            }, socket);
        } catch (IOException e) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Already closed.
            }
        }
    }

    private void serve(InputStream in, OutputStream out, int relayStream, Runnable closer) {
        serve(in, out, relayStream, closer, null);
    }

    private void serve(InputStream in, OutputStream out, int relayStream, Runnable closer, Socket socket) {
        Member me = null;
        try {
            SecureChannel channel = new SecureChannel(in, out, sealer);
            SecureChannel.Message join = channel.receive();
            if (join.type != Room.JOIN) throw new IOException("Not a Kindesk meeting app");
            String[] parts = new String(join.body, StandardCharsets.UTF_8).split("\t", 2);
            String name = Room.cleanName(parts[0]);
            String kind = parts.length > 1 && Room.KIND_WINDOWS.equals(parts[1]) ? Room.KIND_WINDOWS
                    : parts.length > 1 && Room.KIND_WEB.equals(parts[1]) ? Room.KIND_WEB : Room.KIND_ANDROID;
            // Only a connection from this very device can be the host: people on Wi-Fi or the internet never are.
            boolean local = socket != null && socket.getInetAddress().isLoopbackAddress();

            boolean mayBeHost = local && hostId.get() < 0;
            if (!mayBeHost && (roomFlags & Room.F_LOCKED) != 0) {
                channel.send(Room.NOTICE, "This meeting is locked by the host.".getBytes(StandardCharsets.UTF_8));
                throw new IOException("Room locked");
            }
            if (members.size() >= maxPeople() || waiting.size() >= maxPeople()) {
                channel.send(Room.NOTICE, "This meeting is full.".getBytes(StandardCharsets.UTF_8));
                throw new IOException("Room full");
            }

            me = new Member(nextId.getAndIncrement(), name, kind, channel, relayStream, closer);
            if (local && hostId.compareAndSet(-1, me.id)) me.host = true;
            if (socket != null) socket.setSoTimeout(0);
            me.startWriter();
            if (!me.host && (roomFlags & Room.F_WAITING_ROOM) != 0) {
                me.waiting = true;
                waiting.put(me.id, me);
                me.send(sealer.seal(Room.WAITING, new byte[0]));
                sendWaitList();
            } else {
                admit(me);
            }

            while (running && me.open) {
                SecureChannel.Message m = channel.receive();
                if (!me.waiting) route(me, m); // people in the waiting room can say nothing yet
            }
        } catch (SecureChannel.WrongCodeException e) {
            sleepQuietly(1000); // slow down code guessing
        } catch (Exception ignored) {
            // Member left.
        } finally {
            closer.run();
            if (me != null) {
                me.close();
                if (waiting.remove(me.id) != null) {
                    sendWaitList();
                } else if (members.remove(me.id) != null) {
                    pollVotes.remove(me.id);
                    endAllControlFor(me.id);
                    broadcastRoster();
                    if (poll != null) broadcastPoll();
                }
            }
        }
    }

    /** Lets a person into the meeting (straight away, or after the host approved them). */
    private void admit(Member me) throws IOException {
        if (members.size() >= maxPeople()) {
            me.send(sealer.seal(Room.NOTICE, "This meeting is full.".getBytes(StandardCharsets.UTF_8)));
            expel(me, null);
            return;
        }
        waiting.remove(me.id);
        members.put(me.id, me);
        me.waiting = false;
        me.send(sealer.seal(Room.WELCOME, Room.intBytes(me.id)));
        me.send(sealer.seal(Room.ROOM_STATE, roomStateBody()));
        if (webinar()) me.send(sealer.seal(Room.ATTENDEES, Room.intBytes(attendeeCount())));
        if (poll != null) me.send(sealer.seal(Room.POLL, Room.encodePoll(pollWithCounts())));
        if (fleet && !isMod(me)) me.send(sealer.seal(Room.FLEET, Room.intBytes(FLEET_GAP_MS)));
        broadcastRoster();
        sendWaitList();
    }

    private boolean anyViaInternet() {
        for (Member m : members.values()) {
            if (m.viaInternet()) return true;
        }
        return false;
    }

    private void route(Member from, SecureChannel.Message m) throws IOException {
        byte[] body = m.body;
        switch (m.type) {
            case Room.STATE: {
                boolean wantsShare = Room.readFlag(body, 0);
                if (wantsShare && (roomFlags & Room.F_SHARE_LOCKED) != 0 && !isMod(from)) {
                    wantsShare = false; // the host only lets themselves and co-hosts share
                    sendTo(from, Room.MOD_ACTION, new byte[]{Room.ACT_STOP_SHARE});
                }
                boolean wantsMic = Room.readFlag(body, 1);
                boolean wantsCamera = Room.readFlag(body, 2);
                if (attendee(from)) {
                    // In a webinar only the host and panelists are on stage; attendees watch and ask questions.
                    if (wantsShare) sendTo(from, Room.MOD_ACTION, new byte[]{Room.ACT_STOP_SHARE});
                    if (wantsMic) sendTo(from, Room.MOD_ACTION, new byte[]{Room.ACT_MUTE});
                    if (wantsCamera) sendTo(from, Room.MOD_ACTION, new byte[]{Room.ACT_CAMERA_OFF});
                    wantsShare = false;
                    wantsMic = false;
                    wantsCamera = false;
                }
                boolean changed = from.sharing != wantsShare || from.micOn != wantsMic || from.cameraOn != wantsCamera;
                from.sharing = wantsShare;
                from.micOn = wantsMic;
                from.cameraOn = wantsCamera;
                if (!changed) break;
                if (!from.sharing) endAllControlFor(from.id);
                broadcastRoster();
                break;
            }
            case Room.SCREEN:
            case Room.CAMERA: {
                boolean camera = m.type == Room.CAMERA;
                if (body.length == 0 || (camera ? !from.cameraOn : !from.sharing)) break;
                int key = camera ? (from.id | Room.CAMERA_KEY) : from.id;
                byte[] wire = sealer.seal(m.type, Room.withId(from.id, body));
                RelayLink r = relay;
                if (fleet && !isMod(from)) {
                    // A fleet phone's screen goes only to the people controlling the fleet.
                    for (Member other : members.values()) {
                        if (other == from || !isMod(other)) continue;
                        if (!other.viaInternet()) other.sendPicture(key, wire);
                        else if (r != null) r.sendScreenTo(other.relayStream, key, wire);
                    }
                    break;
                }
                for (Member other : members.values()) {
                    if (other == from || !together(other, from)) continue;
                    if (!other.viaInternet()) other.sendPicture(key, wire);
                    else if (breakoutCount > 0 && r != null) r.sendScreenTo(other.relayStream, key, wire);
                }
                if (breakoutCount == 0 && r != null && anyViaInternet()) r.broadcastScreen(from.relayStream, key, wire);
                break;
            }
            case Room.AUDIO: {
                if (!from.micOn || body.length == 0 || body.length > 4 * Room.FRAME_BYTES) break;
                if (Room.loudness(body, body.length) >= SPEAKING_LOUDNESS) from.lastLoud = System.currentTimeMillis();
                byte[] wire = sealer.seal(Room.AUDIO, Room.withId(from.id, body));
                RelayLink r = relay;
                if (fleet && !isMod(from)) {
                    // A fleet phone's voice goes only to the people running the fleet, not to 99 other phones.
                    for (Member other : members.values()) {
                        if (other == from || !isMod(other)) continue;
                        if (!other.viaInternet()) other.sendVoice(wire);
                        else if (r != null && !r.busy()) r.sendTo(other.relayStream, wire);
                    }
                    break;
                }
                for (Member other : members.values()) {
                    if (other == from || !together(other, from)) continue;
                    if (!other.viaInternet()) other.sendVoice(wire);
                    else if (breakoutCount > 0 && r != null && !r.busy()) r.sendTo(other.relayStream, wire);
                }
                if (breakoutCount == 0 && r != null && anyViaInternet()) r.broadcast(from.relayStream, wire, true);
                break;
            }
            case Room.CONTROL_REQUEST: {
                if (body.length < 4) break;
                int targetId = Room.readInt(body);
                Member target = members.get(targetId);
                if (target != null && target != from
                        && (Room.KIND_WINDOWS.equals(target.kind) || Room.KIND_ANDROID.equals(target.kind))) {
                    target.send(sealer.seal(Room.CONTROL_REQUEST, Room.intBytes(from.id)));
                } else {
                    from.send(sealer.seal(Room.CONTROL_REPLY, Room.intAndFlag(targetId, false)));
                }
                break;
            }
            case Room.CONTROL_STATUS: {
                // "Here is where I am" from the phone being asked, to the helper only.
                if (body.length != 5) break;
                Member to = members.get(Room.readInt(body));
                if (to != null && to != from) to.send(sealer.seal(Room.CONTROL_STATUS,
                        Room.withId(from.id, new byte[] {body[4]})));
                break;
            }
            case Room.CONTROL_REPLY: {
                if (body.length < 5) break;
                int requesterId = Room.readInt(body);
                boolean ok = Room.readFlag(body, 4);
                Member requester = members.get(requesterId);
                if (requester == null) break;
                if (ok) {
                    Integer previous = controlGrants.put(from.id, requesterId);
                    if (previous != null && previous != requesterId) {
                        Member old = members.get(previous);
                        if (old != null) old.send(sealer.seal(Room.CONTROL_END, Room.intBytes(from.id)));
                    }
                }
                byte[] reply = Room.intAndFlag(from.id, ok);
                if (body.length >= 6) { // the access level the owner chose
                    reply = java.util.Arrays.copyOf(reply, reply.length + 1);
                    reply[reply.length - 1] = body[5];
                }
                requester.send(sealer.seal(Room.CONTROL_REPLY, reply));
                break;
            }
            case Room.INPUT: {
                if (body.length < 17) break;
                int targetId = Room.readInt(body);
                Integer allowed = controlGrants.get(targetId);
                if (allowed == null || allowed != from.id) break; // not allowed: dropped silently
                Member target = members.get(targetId);
                if (target != null) {
                    target.send(sealer.seal(Room.INPUT, Room.withId(from.id, body, 4, body.length - 4)));
                }
                break;
            }
            case Room.FLEET_CMD: {
                // Same rule as INPUT: only the person this phone allowed may send it commands.
                if (body.length < 5 || body.length > 4096) break;
                int targetId = Room.readInt(body);
                Integer allowed = controlGrants.get(targetId);
                if (allowed == null || allowed != from.id) break;
                Member target = members.get(targetId);
                if (target != null) {
                    target.send(sealer.seal(Room.FLEET_CMD, Room.withId(from.id, body, 4, body.length - 4)));
                }
                break;
            }
            case Room.FLEET_STATE: {
                // What a controlled phone shows now goes only to whoever controls it.
                if (body.length > 512) break;
                Integer ctl = controlGrants.get(from.id);
                Member to = ctl == null ? null : members.get(ctl);
                if (to != null) to.send(sealer.seal(Room.FLEET_STATE, Room.withId(from.id, body)));
                break;
            }
            case Room.CONTROL_END: {
                if (body.length < 4) break;
                int otherId = Room.readInt(body);
                boolean ended = controlGrants.remove(from.id, otherId) || controlGrants.remove(otherId, from.id);
                Member other = members.get(otherId);
                if (ended && other != null) other.send(sealer.seal(Room.CONTROL_END, Room.intBytes(from.id)));
                break;
            }
            case Room.CHAT: {
                if (body.length < 5 || body.length > 4 + 4 * Room.MAX_CHAT) break;
                if (!from.allowChat()) break; // flood protection: short bursts are fine, floods are not
                if ((roomFlags & Room.F_CHAT_LOCKED) != 0 && !isMod(from)) break;
                int target = Room.readInt(body);
                String text = new String(body, 4, body.length - 4, StandardCharsets.UTF_8).trim();
                if (text.isEmpty()) break;
                if (text.length() > Room.MAX_CHAT) text = text.substring(0, Room.MAX_CHAT);
                byte[] payload = text.getBytes(StandardCharsets.UTF_8);
                byte[] wire = sealer.seal(Room.CHAT,
                        ByteBuffer.allocate(8 + payload.length).putInt(from.id).putInt(target).put(payload).array());
                if (target < 0 && attendee(from)) {
                    // A webinar attendee's message is a question for the host and panelists, not for everyone.
                    for (Member mod : members.values()) {
                        if (isMod(mod)) mod.send(wire);
                    }
                    from.send(wire);
                } else if (target < 0) {
                    toRoom(from, wire, false); // in breakout rooms, chat stays inside the room
                } else {
                    Member to = members.get(target);
                    if (to != null) {
                        to.send(wire);
                        if (to != from) from.send(wire);
                    }
                }
                break;
            }
            case Room.HAND: {
                boolean up = Room.readFlag(body, 0);
                if (from.hand != up) {
                    from.hand = up;
                    broadcastRoster();
                }
                break;
            }
            case Room.REACTION: {
                if (body.length < 1 || body[0] < 0 || body[0] >= Room.REACTIONS.length) break;
                long now = System.currentTimeMillis();
                if (now - from.lastReaction < 400) break;
                from.lastReaction = now;
                byte[] rw = sealer.seal(Room.REACTION, Room.withId(from.id, body, 0, 1));
                if (attendee(from)) {
                    for (Member mod : members.values()) {
                        if (isMod(mod)) mod.send(rw);
                    }
                } else {
                    toRoom(from, rw, false);
                }
                break;
            }
            case Room.POLL_VOTE: {
                if (body.length < 8) break;
                ByteBuffer b = ByteBuffer.wrap(body);
                int id = b.getInt();
                int option = b.getInt();
                Room.Poll p = poll;
                if (p != null && p.open && p.id == id && option >= 0 && option < p.options.length) {
                    pollVotes.put(from.id, option);
                    broadcastPoll();
                }
                break;
            }
            case Room.POINTER: {
                // Drawing on a shared screen ("tap here"): seen by everyone in the room, never stored.
                if (body.length < 6 || body.length > 6 + 4 * Room.MAX_POINTER_POINTS) break;
                int owner = Room.readInt(body);
                Integer ctl = controlGrants.get(owner);
                if ((roomFlags & Room.F_SHARE_LOCKED) != 0 && !isMod(from) && (ctl == null || ctl != from.id)
                        && owner != from.id) break;
                toRoom(from, sealer.seal(Room.POINTER, Room.withId(from.id, body)), true);
                break;
            }
            case Room.FILE: {
                // Files pass straight through, locked like everything else; the hub keeps nothing.
                if (body.length < 9 || body.length > 16 + Room.FILE_CHUNK + 600) break;
                if (attendee(from)) break;
                int target = Room.readInt(body);
                if (target < 0 && (roomFlags & Room.F_CHAT_LOCKED) != 0 && !isMod(from)) break;
                byte[] wire = sealer.seal(Room.FILE, Room.withId(from.id, body));
                if (target < 0) {
                    toRoom(from, wire, true);
                } else {
                    Member to = members.get(target);
                    if (to != null && to != from) to.send(wire);
                }
                break;
            }
            case Room.QUIZ:
                quiz(from, body);
                break;
            case Room.WHITEBOARD: {
                if (body.length < 1) break;
                if (body[0] == Room.WB_SYNC) {
                    synchronized (board) {
                        for (Room.Stroke st : board) {
                            byte[] stroke = Room.encodeStroke(st.color, st.width, st.points);
                            byte[] msg = ByteBuffer.allocate(5 + stroke.length)
                                    .putInt(st.from).put(Room.WB_STROKE).put(stroke).array();
                            from.send(sealer.seal(Room.WHITEBOARD, msg));
                        }
                    }
                    break;
                }
                if (body[0] != Room.WB_STROKE) break; // clearing goes through a host command
                if ((roomFlags & Room.F_SHARE_LOCKED) != 0 && !isMod(from)) break;
                Room.Stroke st = Room.decodeStroke(from.id, body, 1);
                if (st == null) break;
                synchronized (board) {
                    board.add(st);
                    while (board.size() > MAX_BOARD_STROKES) board.removeFirst();
                }
                broadcastWire(from, sealer.seal(Room.WHITEBOARD, Room.withId(from.id, body)));
                break;
            }
            case Room.CAPTION: {
                if (body.length < 2 || body.length > 1 + 4 * Room.MAX_CAPTION || !from.micOn) break;
                toRoom(from, sealer.seal(Room.CAPTION, Room.withId(from.id, body)), true);
                break;
            }
            case Room.HOST_CMD:
                hostCommand(from, body);
                break;
            default:
                break;
        }
    }

    private void endAllControlFor(int id) {
        Iterator<Map.Entry<Integer, Integer>> it = controlGrants.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Integer> e = it.next();
            int target = e.getKey();
            int controller = e.getValue();
            if (target == id || controller == id) {
                it.remove();
                int other = target == id ? controller : target;
                Member m = members.get(other);
                if (m != null) {
                    try {
                        m.send(sealer.seal(Room.CONTROL_END, Room.intBytes(id)));
                    } catch (IOException ignored) {
                        // Could not lock message.
                    }
                }
            }
        }
    }

    private final java.util.concurrent.atomic.AtomicBoolean rosterPending = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile long lastRosterAt;

    /**
     * Sends everyone the people list. In big meetings many joins arrive at once, so the list is
     * sent at most every {@link Room#ROSTER_EVERY_MS}: one list for many changes, not one per change.
     */
    private void broadcastRoster() {
        if (members.size() <= Room.ROSTER_BATCH_FROM) {
            sendRosterNow();
            return;
        }
        if (!rosterPending.compareAndSet(false, true)) return; // already on its way
        long wait = Math.max(0, lastRosterAt + Room.ROSTER_EVERY_MS - System.currentTimeMillis());
        Thread t = new Thread(() -> {
            sleepQuietly(wait);
            rosterPending.set(false);
            sendRosterNow();
        }, "kindesk-roster");
        t.setDaemon(true);
        t.start();
    }

    private void sendRosterNow() {
        lastRosterAt = System.currentTimeMillis();
        try {
            List<Room.Person> people = new ArrayList<>();
            List<Room.Person> stage = new ArrayList<>();
            for (Member m : members.values()) {
                Room.Person p = m.toPerson();
                people.add(p);
                if (!attendee(m)) stage.add(p);
            }
            people.sort((a, b) -> Integer.compare(a.id, b.id));
            stage.sort((a, b) -> Integer.compare(a.id, b.id));
            boolean webinar = webinar();
            // In a webinar everyone sees the stage (host and panelists) and a count; only they see the whole list.
            byte[] wire = sealer.seal(Room.ROSTER, Room.encodeRoster(webinar ? stage : people));
            byte[] full = webinar ? sealer.seal(Room.ROSTER, Room.encodeRoster(people)) : null;
            byte[] count = webinar ? sealer.seal(Room.ATTENDEES, Room.intBytes(people.size() - stage.size())) : null;
            for (Member m : members.values()) {
                if (!m.viaInternet()) {
                    m.send(wire);
                    if (count != null) m.send(count);
                }
            }
            RelayLink r = relay;
            if (r != null && anyViaInternet()) {
                r.broadcast(0, wire, false);
                if (count != null) r.broadcast(0, count, false);
            }
            if (full != null) {
                for (Member m : members.values()) {
                    if (isMod(m)) m.send(full);
                }
            }
        } catch (IOException ignored) {
            // Could not build roster.
        }
    }

    private boolean webinar() {
        return (roomFlags & Room.F_WEBINAR) != 0;
    }

    /** In a webinar, everyone except the host and panelists (co-hosts) only watches. */
    private boolean attendee(Member m) {
        return webinar() && !isMod(m);
    }

    private int attendeeCount() {
        int n = 0;
        for (Member m : members.values()) {
            if (attendee(m)) n++;
        }
        return n;
    }

    private int maxPeople() {
        return webinar() ? Room.MAX_WEBINAR : Room.MAX_PEOPLE;
    }

    // ------------------------------------------------------------------ host powers

    private static boolean isMod(Member m) {
        return m.host || m.cohost;
    }

    private byte[] wire(byte type, byte[] body) {
        try {
            return sealer.seal(type, body);
        } catch (IOException e) {
            return null;
        }
    }

    private void sendTo(Member m, byte type, byte[] body) {
        byte[] w = wire(type, body);
        if (w != null) m.send(w);
    }

    /** Sends one locked message to everyone in the room (except skip, if given), Wi-Fi and internet alike. */
    private void broadcastWire(Member skip, byte[] wire) {
        if (wire == null) return;
        for (Member m : members.values()) {
            if (m != skip && !m.viaInternet()) m.send(wire);
        }
        RelayLink r = relay;
        if (r != null && anyViaInternet()) r.broadcast(skip != null ? skip.relayStream : 0, wire, false);
    }

    private void hostCommand(Member from, byte[] body) {
        if (!isMod(from) || body.length < 6) return;
        byte cmd = body[0];
        int target = ByteBuffer.wrap(body, 1, 4).getInt();
        boolean flag = body[5] != 0;
        Member t = members.get(target);
        switch (cmd) {
            case Room.HC_MUTE:
                if (t != null && !t.host) {
                    forceMute(t);
                    broadcastRoster();
                }
                break;
            case Room.HC_MUTE_ALL:
                for (Member m : members.values()) {
                    if (!m.host && m != from) forceMute(m);
                }
                broadcastRoster();
                break;
            case Room.HC_REMOVE:
                // Nobody can remove the host, and only the host can remove a co-host.
                if (t != null && !t.host && (!t.cohost || from.host)) expel(t, "The host removed you from the meeting.");
                break;
            case Room.HC_LOCK:
                setFlag(Room.F_LOCKED, flag);
                break;
            case Room.HC_CHAT_LOCK:
                setFlag(Room.F_CHAT_LOCKED, flag);
                break;
            case Room.HC_SHARE_LOCK:
                setFlag(Room.F_SHARE_LOCKED, flag);
                if (flag) {
                    for (Member m : members.values()) {
                        if (m.sharing && !isMod(m)) stopSharing(m);
                    }
                    broadcastRoster();
                }
                break;
            case Room.HC_WAITING:
                setFlag(Room.F_WAITING_ROOM, flag);
                if (!flag) admitAllWaiting();
                break;
            case Room.HC_COHOST:
                if (from.host && t != null && !t.host) {
                    t.cohost = flag;
                    if (flag) t.hand = false; // a raised hand was answered: now a panelist
                    if (!flag && webinar()) {
                        // Back in the audience: off stage.
                        if (t.micOn) forceMute(t);
                        if (t.sharing) stopSharing(t);
                        if (t.cameraOn) {
                            t.cameraOn = false;
                            sendTo(t, Room.MOD_ACTION, new byte[]{Room.ACT_CAMERA_OFF});
                        }
                    }
                    broadcastRoster();
                    sendWaitList();
                }
                break;
            case Room.HC_STOP_SHARE:
                if (t != null && !t.host && t.sharing) {
                    stopSharing(t);
                    broadcastRoster();
                }
                break;
            case Room.HC_ADMIT: {
                Member w = waiting.get(target);
                if (w != null) admitQuietly(w);
                break;
            }
            case Room.HC_DENY: {
                Member w = waiting.get(target);
                if (w != null) expel(w, "The host did not let you in.");
                break;
            }
            case Room.HC_ADMIT_ALL:
                admitAllWaiting();
                break;
            case Room.HC_POLL_START:
                startPoll(body, 6);
                break;
            case Room.HC_POLL_END: {
                Room.Poll p = poll;
                if (p != null && p.open) {
                    poll = new Room.Poll(p.id, false, p.question, p.options, p.counts);
                    broadcastPoll();
                }
                break;
            }
            case Room.HC_LOWER_HANDS:
                for (Member m : members.values()) m.hand = false;
                broadcastRoster();
                break;
            case Room.HC_RECORD:
                setFlag(Room.F_RECORDING, flag);
                break;
            case Room.HC_NOTES:
                setFlag(Room.F_NOTES, flag);
                break;
            case Room.HC_WEBINAR:
                if (!from.host) break; // only the host turns a meeting into a webinar
                if (flag && breakoutCount > 0) closeBreakout();
                setFlag(Room.F_WEBINAR, flag);
                if (flag) {
                    for (Member m : members.values()) {
                        if (!attendee(m)) continue;
                        if (m.micOn) forceMute(m);
                        if (m.sharing) stopSharing(m);
                        if (m.cameraOn) {
                            m.cameraOn = false;
                            sendTo(m, Room.MOD_ACTION, new byte[]{Room.ACT_CAMERA_OFF});
                        }
                    }
                }
                broadcastRoster();
                break;
            case Room.HC_BREAKOUT_OPEN:
                if (webinar()) break; // a webinar has no breakout rooms
                openBreakout(from, target, flag);
                break;
            case Room.HC_BREAKOUT_MOVE: {
                if (t == null || body.length < 10 || breakoutCount == 0) break;
                int room = ByteBuffer.wrap(body, 6, 4).getInt();
                if (room < 0 || room > breakoutCount) break;
                if (t.host && t != from) break; // only the host moves the host
                t.room = room;
                broadcastRoster();
                break;
            }
            case Room.HC_BREAKOUT_CLOSE:
                closeBreakout();
                break;
            case Room.HC_BROADCAST: {
                if (body.length <= 6) break;
                String text = new String(body, 6, body.length - 6, StandardCharsets.UTF_8).trim();
                if (text.isEmpty()) break;
                if (text.length() > Room.MAX_CHAT) text = text.substring(0, Room.MAX_CHAT);
                byte[] payload = text.getBytes(StandardCharsets.UTF_8);
                broadcastWire(null, wire(Room.CHAT, ByteBuffer.allocate(8 + payload.length)
                        .putInt(from.id).putInt(Room.CHAT_BROADCAST).put(payload).array()));
                break;
            }
            case Room.HC_WB_CLEAR:
                synchronized (board) {
                    board.clear();
                }
                broadcastWire(null, wire(Room.WHITEBOARD,
                        ByteBuffer.allocate(5).putInt(from.id).put(Room.WB_CLEAR).array()));
                break;
            default:
                break;
        }
    }

    /** The hub also switches the member's mic off, so a muted person stays muted even if their app ignores us. */
    private void forceMute(Member m) {
        m.micOn = false;
        sendTo(m, Room.MOD_ACTION, new byte[]{Room.ACT_MUTE});
    }

    private void stopSharing(Member m) {
        m.sharing = false;
        endAllControlFor(m.id);
        sendTo(m, Room.MOD_ACTION, new byte[]{Room.ACT_STOP_SHARE});
    }

    /** New meetings start with the waiting room on: the host admits each person. */
    void startWithWaitingRoom() {
        roomFlags |= Room.F_WAITING_ROOM;
    }

    private void setFlag(int flag, boolean on) {
        roomFlags = on ? (roomFlags | flag) : (roomFlags & ~flag);
        broadcastWire(null, wire(Room.ROOM_STATE, roomStateBody()));
    }

    private byte[] roomStateBody() {
        return new byte[]{(byte) roomFlags, (byte) breakoutCount};
    }

    // ------------------------------------------------------------------ breakout rooms

    /** True when a and b can see and hear each other (same room). */
    private boolean together(Member a, Member b) {
        return breakoutCount == 0 || a.room == b.room;
    }

    /** One locked message to everyone in from's room (skip from if asked). */
    // ------------------------------------------------------------------ class quiz (scores kept only in this meeting)

    private int quizId = -1;
    private int quizOptions;
    private int quizSeconds;
    private long quizStart;
    private boolean quizOpen;
    private final Map<Integer, int[]> quizAnswers = new java.util.HashMap<>(); // member -> {option, ms}
    private final Map<String, Integer> quizScores = new java.util.HashMap<>(); // name -> points

    private synchronized void quiz(Member from, byte[] body) throws IOException {
        if (body.length < 6) return;
        byte kind = body[0];
        int id = ByteBuffer.wrap(body, 1, 4).getInt();
        if (kind == Room.QZ_START && isMod(from)) {
            if (body.length > 6 + 2000) return;
            String text = new String(body, 6, body.length - 6, StandardCharsets.UTF_8);
            int n = text.split("\t", -1).length - 1;
            if (n < 2 || n > 4) return;
            quizId = id;
            quizOptions = n;
            quizSeconds = Math.max(5, Math.min(120, body[5] & 0xFF));
            quizStart = System.currentTimeMillis();
            quizOpen = true;
            quizAnswers.clear();
            broadcastWire(null, sealer.seal(Room.QUIZ, body));
        } else if (kind == Room.QZ_ANSWER && quizOpen && id == quizId && body.length >= 6) {
            int opt = body[5] & 0xFF;
            long ms = System.currentTimeMillis() - quizStart;
            if (opt >= quizOptions || ms > quizSeconds * 1000L + 3000 || quizAnswers.containsKey(from.id)) return;
            quizAnswers.put(from.id, new int[] {opt, (int) ms});
            byte[] count = sealer.seal(Room.QUIZ, ByteBuffer.allocate(9).put(Room.QZ_ANSWER).putInt(id)
                    .putInt(quizAnswers.size()).array());
            for (Member m : members.values()) if (isMod(m)) m.send(count);
        } else if (kind == Room.QZ_END && isMod(from) && id == quizId && body.length >= 6) {
            quizOpen = false;
            int correct = body[5] & 0xFF;
            int[] counts = new int[quizOptions];
            for (Map.Entry<Integer, int[]> e : quizAnswers.entrySet()) {
                int[] a = e.getValue();
                counts[a[0]]++;
                Member m = members.get(e.getKey());
                if (m == null || a[0] != correct) continue;
                // Right answer: 500 points, plus up to 500 more for answering fast.
                double left = Math.max(0, 1 - a[1] / (quizSeconds * 1000.0));
                quizScores.merge(m.name, 500 + (int) Math.round(500 * left), Integer::sum);
            }
            List<Map.Entry<String, Integer>> top = new java.util.ArrayList<>(quizScores.entrySet());
            top.sort((x, y) -> y.getValue() - x.getValue());
            StringBuilder lb = new StringBuilder();
            for (int i = 0; i < Math.min(10, top.size()); i++) {
                lb.append(top.get(i).getKey().replace('\t', ' ').replace('\n', ' ')).append('\t')
                        .append(top.get(i).getValue()).append('\n');
            }
            byte[] names = lb.toString().getBytes(StandardCharsets.UTF_8);
            ByteBuffer b = ByteBuffer.allocate(7 + 4 * counts.length + names.length);
            b.put(Room.QZ_RESULT).putInt(id).put((byte) correct).put((byte) counts.length);
            for (int c : counts) b.putInt(c);
            b.put(names);
            broadcastWire(null, sealer.seal(Room.QUIZ, b.array()));
        }
    }

    private void toRoom(Member from, byte[] wire, boolean skipFrom) {
        if (wire == null) return;
        if (breakoutCount == 0) {
            broadcastWire(skipFrom ? from : null, wire);
            return;
        }
        for (Member m : members.values()) {
            if ((m != from || !skipFrom) && m.room == from.room) m.send(wire);
        }
    }

    private void openBreakout(Member from, int count, boolean auto) {
        count = Math.max(2, Math.min(Room.MAX_BREAKOUT_ROOMS, count));
        breakoutCount = count;
        if (auto) {
            int next = 0;
            List<Member> list = new ArrayList<>(members.values());
            list.sort((a, b) -> Integer.compare(a.id, b.id));
            for (Member m : list) {
                if (m.host || m.cohost) {
                    m.room = 0; // hosts stay in the main room and can visit
                } else {
                    m.room = 1 + (next++ % count);
                }
            }
        }
        roomFlags |= Room.F_BREAKOUT;
        broadcastWire(null, wire(Room.ROOM_STATE, roomStateBody()));
        broadcastRoster();
    }

    private void closeBreakout() {
        for (Member m : members.values()) m.room = 0;
        breakoutCount = 0;
        roomFlags &= ~Room.F_BREAKOUT;
        broadcastWire(null, wire(Room.ROOM_STATE, roomStateBody()));
        broadcastRoster();
    }

    /** Tells the person why, then disconnects them a moment later so the message gets through. */
    private void expel(Member t, String text) {
        if (text != null) sendTo(t, Room.NOTICE, text.getBytes(StandardCharsets.UTF_8));
        Thread th = new Thread(() -> {
            sleepQuietly(400);
            t.close();
        }, "kindesk-room-expel");
        th.setDaemon(true);
        th.start();
    }

    private void admitQuietly(Member w) {
        try {
            admit(w);
        } catch (IOException ignored) {
            // Could not lock message.
        }
    }

    private void admitAllWaiting() {
        for (Member w : new ArrayList<>(waiting.values())) admitQuietly(w);
    }

    private void sendWaitList() {
        try {
            List<Room.Waiting> list = new ArrayList<>();
            for (Member w : waiting.values()) list.add(new Room.Waiting(w.id, w.name));
            list.sort((a, b) -> Integer.compare(a.id, b.id));
            byte[] w = sealer.seal(Room.WAIT_LIST, Room.encodeWaitList(list));
            for (Member m : members.values()) {
                if (isMod(m)) m.send(w);
            }
        } catch (IOException ignored) {
            // Could not build the list.
        }
    }

    private void startPoll(byte[] body, int offset) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(body, offset, body.length - offset));
            String q = in.readUTF().trim();
            int n = in.readInt();
            if (q.isEmpty() || n < 2 || n > Room.MAX_POLL_OPTIONS) return;
            String[] options = new String[n];
            for (int i = 0; i < n; i++) {
                options[i] = in.readUTF().trim();
                if (options[i].isEmpty()) return;
                if (options[i].length() > 100) options[i] = options[i].substring(0, 100);
            }
            if (q.length() > 200) q = q.substring(0, 200);
            pollVotes.clear();
            poll = new Room.Poll(++pollSeq, true, q, options, new int[n]);
            broadcastPoll();
        } catch (IOException ignored) {
            // Damaged poll: ignore.
        }
    }

    private Room.Poll pollWithCounts() {
        Room.Poll p = poll;
        if (p == null) return null;
        int[] counts = new int[p.options.length];
        for (Map.Entry<Integer, Integer> e : pollVotes.entrySet()) {
            if (members.containsKey(e.getKey()) && e.getValue() >= 0 && e.getValue() < counts.length) counts[e.getValue()]++;
        }
        return new Room.Poll(p.id, p.open, p.question, p.options, counts);
    }

    private void broadcastPoll() {
        try {
            broadcastWire(null, sealer.seal(Room.POLL, Room.encodePoll(pollWithCounts())));
        } catch (IOException ignored) {
            // Could not build the poll.
        }
    }

    /** Every quarter second: tell everyone who is talking, but only when it changed. */
    private void tickSpeaking() {
        long now = System.currentTimeMillis();
        Set<Integer> now_ = new HashSet<>();
        for (Member m : members.values()) {
            if (m.micOn && now - m.lastLoud <= SPEAKING_MS) now_.add(m.id);
        }
        if (now_.equals(lastSpeaking)) return;
        lastSpeaking = now_;
        List<Integer> ids = new ArrayList<>(now_);
        broadcastWire(null, wire(Room.SPEAKING, Room.encodeSpeaking(ids)));
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
