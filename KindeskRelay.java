package app.kindesk;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Kindesk internet server ("relay").
 *
 * Lets devices on different networks join one meeting. The meeting host connects here
 * and opens a room; members connect with the same one-way room number and are passed
 * through to the host. Everything passing through is already locked with the room code,
 * which this server never sees. It stores nothing and keeps no logs of content.
 *
 * Run: java app.kindesk.KindeskRelay   (listens on $PORT, default 8080)
 */
public final class KindeskRelay {

    static final int MAX_MEMBERS_PER_ROOM = 1000;
    static final int MAX_ROOMS = 500;
    static final String REPLACED = "This code was opened again on another phone or computer.";

    private final Map<String, RelayRoom> rooms = new ConcurrentHashMap<>();
    private final AtomicLong bytesOut = new AtomicLong();
    private final Map<Conn, Boolean> all = new ConcurrentHashMap<>();
    private final KindeskAccounts accounts = KindeskAccounts.fromEnvironment();
    private final KindeskAdmin admin = KindeskAdmin.fromEnvironment();
    private final KindeskPro pro = KindeskPro.fromEnvironment();

    KindeskRelay() {
        admin.connect(() -> all.size(), bytesOut::get, () -> {
            java.util.List<KindeskAdmin.Live> list = new java.util.ArrayList<>();
            for (RelayRoom r : rooms.values()) list.add(new KindeskAdmin.Live(1 + r.members.size(), r.started));
            return list;
        }, accounts::createdTimes);
        admin.proStats(pro::statsJson);
        admin.userIdOf(e -> Account.userIdFor(e.trim()));
        admin.granter((email, plan, days) -> {
            if (email == null || !email.contains("@")) return "Type the email of their Kindesk account.";
            if (!plan.matches("free|care|pro|institution")) return "Unknown plan.";
            pro.grant(Account.userIdFor(email.trim()), plan, days);
            return "free".equals(plan) ? "Plan removed for " + email.trim() + "."
                    : "Done: " + email.trim() + " has " + plan + " for " + days + " days.";
        });
        Thread sampler = new Thread(() -> {
            int n = 0;
            while (true) {
                try {
                    Thread.sleep(5_000);
                } catch (InterruptedException e) {
                    return;
                }
                admin.sample();
                if (++n % 60 == 0) admin.save();
            }
        }, "relay-stats");
        sampler.setDaemon(true);
        sampler.start();
    }
    private final String webPage = loadWebPage();
    private final String downloadPage = loadText("download.html", GET_PAGE);
    private final String deletePage = loadText("web-delete.html", "<p>Delete your account in the Kindesk app.</p>");
    private final String privacyPage = privacyHtml(loadText("PRIVACY_POLICY.md", "Kindesk privacy policy"));

    public static void main(String[] args) throws IOException {
        int port = 8080;
        String env = System.getenv("PORT");
        if (env != null && !env.isEmpty()) port = Integer.parseInt(env.trim());
        if (args.length > 0) port = Integer.parseInt(args[0]);
        new KindeskRelay().run(port);
    }

    void run(int port) throws IOException {
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(port), 256);
        System.out.println("Kindesk relay listening on port " + port);
        Thread pinger = new Thread(this::pingLoop, "relay-ping");
        pinger.setDaemon(true);
        pinger.start();
        while (true) {
            Socket s = ss.accept();
            Thread t = new Thread(() -> handle(s), "relay-conn");
            t.setDaemon(true);
            t.start();
        }
    }

    /** Starts the server in the background (for tests). Returns the port. */
    int startInBackground(int port) throws IOException {
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(port), 256);
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Socket s = ss.accept();
                    Thread h = new Thread(() -> handle(s), "relay-conn");
                    h.setDaemon(true);
                    h.start();
                } catch (IOException e) {
                    return;
                }
            }
        }, "relay-accept");
        t.setDaemon(true);
        t.start();
        return ss.getLocalPort();
    }

    private void pingLoop() {
        while (true) {
            try {
                Thread.sleep(20_000);
            } catch (InterruptedException e) {
                return;
            }
            for (Conn c : all.keySet()) c.ping();
        }
    }

    // ------------------------------------------------------------------ one connection

    private final class Conn {
        final WebSocket ws;
        volatile boolean open = true;
        volatile int stream;          // member stream number (0 for host)
        volatile RelayRoom room;
        final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(1024);
        final Map<Integer, byte[]> screens = new ConcurrentHashMap<>();
        final Semaphore wake = new Semaphore(0);

        Conn(WebSocket ws) {
            this.ws = ws;
        }

        void send(byte[] frame) {
            if (open && queue.offer(frame)) wake.release();
        }

        void sendDroppable(byte[] frame) {
            if (open && queue.remainingCapacity() > 128 && queue.offer(frame)) wake.release();
        }

        void sendScreen(int key, byte[] frame) {
            if (!open) return;
            screens.put(key, frame);
            wake.release();
        }

        void ping() {
            try {
                if (open) ws.ping();
            } catch (IOException e) {
                close();
            }
        }

        void startWriter() {
            Thread t = new Thread(() -> {
                try {
                    while (open) {
                        wake.tryAcquire(500, TimeUnit.MILLISECONDS);
                        wake.drainPermits();
                        drain();
                        Iterator<Integer> it = screens.keySet().iterator();
                        while (it.hasNext()) {
                            byte[] f = screens.remove(it.next());
                            if (f != null) {
                                ws.send(f);
                                bytesOut.addAndGet(f.length);
                            }
                            drain();
                        }
                    }
                } catch (IOException | InterruptedException ignored) {
                    // Gone.
                } finally {
                    close();
                }
            }, "relay-writer");
            t.setDaemon(true);
            t.start();
        }

        private void drain() throws IOException {
            byte[] f;
            while ((f = queue.poll()) != null) {
                ws.send(f);
                bytesOut.addAndGet(f.length);
            }
        }

        void close() {
            if (!open) return;
            open = false;
            wake.release();
            ws.close();
        }
    }

    private static final class RelayRoom {
        final String id;
        final Conn host;
        final Map<Integer, Conn> members = new ConcurrentHashMap<>();
        final AtomicInteger nextStream = new AtomicInteger(1);
        final long started = System.currentTimeMillis();

        RelayRoom(String id, Conn host) {
            this.id = id;
            this.host = host;
        }
    }

    // ------------------------------------------------------------------ handling

    private void handle(Socket s) {
        WebSocket ws;
        try {
            s.setSoTimeout(20_000);
            s.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(s.getInputStream(), 64 * 1024);
            String head = WebSocket.readHttpHead(in);
            String first = head.split("\r\n", 2)[0];
            boolean upgrade = "websocket".equalsIgnoreCase(String.valueOf(WebSocket.header(head, "Upgrade")));
            if (!upgrade) {
                String[] parts = first.split(" ");
                String path = parts.length > 1 ? parts[1] : "/";
                if (path.equals("/admin") || path.startsWith("/admin/") || path.startsWith("/admin?")) {
                    String who = WebSocket.header(head, "X-Forwarded-For");
                    if (who == null) who = String.valueOf(s.getInetAddress());
                    admin.handle(s, in, head, first, path, who.split(",")[0].trim());
                } else if (path.startsWith("/api/")) {
                    api(s, in, head, first, path);
                } else if (path.equals("/privacy") || path.startsWith("/privacy?")) {
                    htmlResponse(s, first.startsWith("HEAD ") ? "" : privacyPage);
                } else if (path.equals("/delete-account") || path.startsWith("/delete-account?")) {
                    webResponse(s, first.startsWith("HEAD ") ? "" : deletePage);
                } else if (path.equals("/manifest.webmanifest")) {
                    fileResponse(s, "application/manifest+json", MANIFEST.getBytes(StandardCharsets.UTF_8));
                } else if (path.equals("/icon-192.png") || path.equals("/icon-512.png")) {
                    fileResponse(s, "image/png", loadBytes(path.substring(1)));
                } else if (path.equals("/web") || path.startsWith("/web?") || path.startsWith("/web#")) {
                    if (first.startsWith("GET ")) admin.siteHit("visit.web");
                    webResponse(s, first.startsWith("HEAD ") ? "" : webPage);
                } else if (path.startsWith("/dl/")) {
                    // Download buttons on our website: counted here, then the file comes from GitHub releases.
                    String f = DOWNLOADS.get(path.substring(4));
                    if (f == null) {
                        htmlResponse(s, downloadPage);
                    } else {
                        if (first.startsWith("GET ")) admin.siteHit("dl." + path.substring(4));
                        redirect(s, "https://github.com/BODARE/KINDESK/releases/latest/download/" + f);
                    }
                } else if (path.equals("/get") || path.startsWith("/get?") || path.equals("/download")
                        || path.equals("/") || path.startsWith("/?")) {
                    if (first.startsWith("GET ")) admin.siteHit("visit.download");
                    htmlResponse(s, first.startsWith("HEAD ") ? "" : downloadPage);
                } else if (path.equals("/status")) {
                    plainResponse(s, first.startsWith("HEAD ") ? "" : "Kindesk relay is running.\n");
                } else if (path.startsWith("/join")) {
                    htmlResponse(s, first.startsWith("HEAD ") ? "" : JOIN_PAGE);
                } else {
                    plainResponse(s, first.startsWith("HEAD ") ? "" : "Kindesk relay is running. Rooms open: "
                            + rooms.size() + ". Accounts: " + accounts.userCount() + "\n");
                }
                return;
            }
            ws = WebSocket.accept(s, in, head);
            s.setSoTimeout(60_000); // must say hello within a minute
        } catch (IOException e) {
            closeQuietly(s);
            return;
        }

        Conn c = new Conn(ws);
        all.put(c, Boolean.TRUE);
        try {
            byte[] hello = ws.read();
            s.setSoTimeout(0);
            if (hello.length < 5 + 16) throw new IOException("bad hello");
            String roomId = new String(hello, 5, hello.length - 5, StandardCharsets.UTF_8);
            if (!roomId.matches("[0-9a-f]{32}")) throw new IOException("bad room id");
            c.startWriter();
            if (hello[0] == RelayLink.HELLO_HOST) {
                runHost(c, roomId);
            } else if (hello[0] == RelayLink.HELLO_JOIN) {
                runMember(c, roomId);
            }
        } catch (IOException ignored) {
            // Connection ended.
        } finally {
            all.remove(c);
            c.close();
        }
    }

    private void runHost(Conn c, String roomId) throws IOException {
        if (rooms.size() >= MAX_ROOMS) {
            admin.refusedBusy();
            refuse(c, "The internet server is busy. Please try again later.");
            return;
        }
        RelayRoom room = new RelayRoom(roomId, c);
        RelayRoom existing = rooms.putIfAbsent(roomId, room);
        if (existing != null) {
            // The same phone coming back (new network, app reopened) or a dropped connection that the server
            // has not noticed yet. Only someone with the code can make this room number, so the newest wins.
            if (!rooms.replace(roomId, existing, room)) {
                refuse(c, "A meeting with this code is already running.");
                return;
            }
            existing.host.send(RelayLink.frame(RelayLink.ERROR, 0,
                    REPLACED.getBytes(StandardCharsets.UTF_8)));
            closeLater(existing.host);
        }
        c.room = room;
        admin.meetingStarted();
        c.send(RelayLink.frame(RelayLink.READY, 0, new byte[0]));
        try {
            while (c.open) {
                byte[] m = c.ws.read();
                if (m.length < 5) continue;
                int stream = ByteBuffer.wrap(m, 1, 4).getInt();
                switch (m[0]) {
                    case RelayLink.DATA: {
                        Conn member = room.members.get(stream);
                        if (member != null) member.send(RelayLink.frame(RelayLink.DATA, 0, Room.tail(m, 5)));
                        break;
                    }
                    case RelayLink.BCAST: {
                        byte[] out = RelayLink.frame(RelayLink.DATA, 0, Room.tail(m, 5));
                        for (Conn member : room.members.values()) {
                            if (member.stream != stream) member.sendDroppable(out);
                        }
                        break;
                    }
                    case RelayLink.BCAST_SCREEN: {
                        if (m.length < 9) break;
                        int key = ByteBuffer.wrap(m, 5, 4).getInt();
                        byte[] out = RelayLink.frame(RelayLink.DATA, 0, Room.tail(m, 9));
                        for (Conn member : room.members.values()) {
                            if (member.stream != stream) member.sendScreen(key, out);
                        }
                        break;
                    }
                    case RelayLink.SCREEN_TO: {
                        if (m.length < 9) break;
                        int key = ByteBuffer.wrap(m, 5, 4).getInt();
                        Conn member = room.members.get(stream);
                        if (member != null) member.sendScreen(key, RelayLink.frame(RelayLink.DATA, 0, Room.tail(m, 9)));
                        break;
                    }
                    case RelayLink.CLOSE: {
                        Conn member = room.members.remove(stream);
                        if (member != null) member.close();
                        break;
                    }
                    default:
                        break;
                }
            }
        } finally {
            rooms.remove(roomId, room);
            byte[] bye = RelayLink.frame(RelayLink.ERROR, 0,
                    "The host ended the meeting.".getBytes(StandardCharsets.UTF_8));
            for (Conn member : room.members.values()) {
                member.send(bye);
                closeLater(member);
            }
            room.members.clear();
        }
    }

    private void runMember(Conn c, String roomId) throws IOException {
        RelayRoom room = rooms.get(roomId);
        if (room == null || !room.host.open) {
            refuse(c, "No meeting is running with this code. Check the code, and ask the host to start "
                    + "the meeting with internet joining turned on.");
            return;
        }
        if (room.members.size() >= MAX_MEMBERS_PER_ROOM) {
            admin.refusedBusy();
            refuse(c, "This meeting is full.");
            return;
        }
        int stream = room.nextStream.getAndIncrement();
        c.stream = stream;
        c.room = room;
        room.members.put(stream, c);
        admin.personJoined();
        c.send(RelayLink.frame(RelayLink.READY, stream, new byte[0]));
        room.host.send(RelayLink.frame(RelayLink.OPEN, stream, new byte[0]));
        try {
            while (c.open && room.host.open) {
                byte[] m = c.ws.read();
                if (m.length >= 5 && m[0] == RelayLink.DATA) {
                    room.host.send(RelayLink.frame(RelayLink.DATA, stream, Room.tail(m, 5)));
                }
            }
        } finally {
            if (room.members.remove(stream) != null) {
                room.host.send(RelayLink.frame(RelayLink.CLOSE, stream, new byte[0]));
            }
        }
    }

    /** Tells the device why, and gives the writer a moment to deliver it before closing. */
    private void refuse(Conn c, String reason) {
        c.send(RelayLink.frame(RelayLink.ERROR, 0, reason.getBytes(StandardCharsets.UTF_8)));
        try {
            Thread.sleep(1000);
        } catch (InterruptedException ignored) {
            // Close now.
        }
    }

    /** Close after the writer had a moment to send the last message. */
    private static void closeLater(Conn c) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
                // Close now.
            }
            c.close();
        }, "relay-close");
        t.setDaemon(true);
        t.start();
    }

    /**
     * The page an invite link opens. The meeting code is after "#" in the link, which the browser
     * never sends to this server; only the page's own script in the person's browser reads it.
     */
    /**
     * The download page that posters, flyers and QR codes point to. Printed material keeps this one
     * address; when Kindesk is on the Play Store, only this page changes.
     */
    static final String GET_PAGE = "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "<title>Get Kindesk</title><link rel=\"icon\" href=\"/icon-192.png\"><style>"
            + "body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,'Noto Sans Devanagari',sans-serif;background:#14112E;"
            + "color:#F7F6FB;display:flex;min-height:100vh;align-items:center;justify-content:center}"
            + ".card{background:#F7F6FB;color:#14112E;border-radius:24px;padding:32px 28px;max-width:420px;width:88%;text-align:center}"
            + "img{width:84px;height:84px;border-radius:20px}h1{font-size:28px;margin:14px 0 4px}"
            + ".tag{color:#7E3BED;font-weight:700;margin:4px 0 2px}.sub{color:#4B4766;margin:2px 0 18px;line-height:1.5}"
            + "a.btn{display:block;border-radius:14px;padding:15px;font-size:17px;font-weight:700;margin:10px 0;text-decoration:none}"
            + ".primary{background:#7E3BED;color:#F7F6FB}.soft{background:#ECEAF6;color:#7E3BED}"
            + ".small{font-size:13px;color:#4B4766;margin-top:16px;line-height:1.5}</style></head><body><div class=\"card\">"
            + "<img src=\"/icon-192.png\" alt=\"Kindesk\"><h1>Kindesk</h1>"
            + "<p class=\"tag\">Be there, from anywhere.</p>"
            + "<p class=\"sub\">\u0926\u0942\u0930 \u0905\u0938\u0942\u0928\u0939\u0940, \u0938\u094b\u092c\u0924 \u00b7 "
            + "\u0926\u0942\u0930 \u0930\u0939\u0915\u0930 \u092d\u0940, \u0938\u093e\u0925 \u092e\u0947\u0902</p>"
            + "<a class=\"btn primary\" href=\"https://github.com/BODARE/KINDESK/releases/latest/download/Kindesk.apk\">"
            + "Download for Android</a>"
            + "<a class=\"btn soft\" href=\"https://github.com/BODARE/KINDESK/releases/latest/download/Kindesk-Setup.exe\">"
            + "Download for Windows</a>"
            + "<a class=\"btn soft\" href=\"/web\">Join a meeting in this browser</a>"
            + "<p class=\"small\">Free. Help family on their phone, only after they tap Allow. "
            + "On Android, if asked, allow installing from your browser.</p></div></body></html>";

    static final String JOIN_PAGE = "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "<title>Join a Kindesk meeting</title><style>"
            + "body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#14112E;color:#F7F6FB;"
            + "display:flex;min-height:100vh;align-items:center;justify-content:center}"
            + ".card{background:#F7F6FB;color:#14112E;border-radius:24px;padding:32px 28px;max-width:420px;width:88%;text-align:center}"
            + ".logo{width:72px;height:72px}h1{font-size:26px;margin:14px 0 6px}p{color:#4B4766;line-height:1.5;margin:8px 0}"
            + ".code{font-size:30px;font-weight:800;letter-spacing:3px;color:#7E3BED;background:#ECEAF6;border-radius:14px;padding:14px;margin:18px 0}"
            + "a.btn,button{display:block;width:100%;box-sizing:border-box;border:0;border-radius:14px;padding:15px;font-size:17px;"
            + "font-weight:700;margin:10px 0;text-decoration:none;cursor:pointer}"
            + ".primary{background:#7E3BED;color:#F7F6FB}.soft{background:#ECEAF6;color:#7E3BED}"
            + ".small{font-size:13px;color:#4B4766;margin-top:18px}</style></head><body><div class=\"card\">"
            + "<svg class=\"logo\" viewBox=\"0 0 200 200\" aria-label=\"Kindesk\"><rect width=\"200\" height=\"200\" rx=\"45\" fill=\"#7E3BED\"/>"
            + "<g stroke=\"#FFFFFF\" stroke-width=\"22\" stroke-linecap=\"round\" fill=\"none\">"
            + "<line x1=\"68\" y1=\"36\" x2=\"68\" y2=\"114\"/><line x1=\"68\" y1=\"106\" x2=\"136\" y2=\"36\"/>"
            + "<line x1=\"79\" y1=\"83\" x2=\"136\" y2=\"154\"/></g><circle cx=\"68\" cy=\"150\" r=\"13\" fill=\"#C6FF34\"/></svg>"
            + "<h1>Join the meeting</h1><p>You have been invited to a Kindesk meeting.</p>"
            + "<div class=\"code\" id=\"code\">\u2014</div>"
            + "<a class=\"btn primary\" id=\"open\" href=\"#\">Open in Kindesk app</a>"
            + "<a class=\"btn soft\" id=\"web\" href=\"/web\">Join in this browser (no app)</a>"
            + "<button class=\"soft\" id=\"copy\">Copy meeting code</button>"
            + "<p class=\"small\">On a computer: open Kindesk, click <b>Join</b> and paste this link or the code.</p>"
            + "<a class=\"btn soft\" id=\"get\" href=\"" + Room.DOWNLOAD_URL + "\" target=\"_blank\" "
            + "rel=\"noopener noreferrer\">No app yet? Download Kindesk from GitHub</a>"
            + "<p class=\"small\">Private: the code never leaves your device. Screens, cameras and voices are "
            + "encrypted with it.</p></div><script>"
            + "var c=(location.hash||'').replace('#','').toUpperCase().replace(/[^A-Z0-9-]/g,'');"
            + "var host=location.host;document.getElementById('code').textContent=c||'No code in this link';"
            + "var deep='kindesk://join?code='+encodeURIComponent(c)+'&server='+encodeURIComponent(host);"
            + "var a=document.getElementById('open');"
            + "if(/Android/i.test(navigator.userAgent)){a.href='intent://join?code='+encodeURIComponent(c)+'&server='"
            + "+encodeURIComponent(host)+'#Intent;scheme=kindesk;package=app.kindesk;end';}else{a.href=deep;}"
            + "document.getElementById('web').href='/web#'+encodeURIComponent(c);"
            + "document.getElementById('copy').onclick=function(){if(navigator.clipboard){navigator.clipboard.writeText(c);}"
            + "this.textContent='Code copied';};</script></body></html>";

    static final Map<String, String> DOWNLOADS = Map.of("android", "Kindesk.apk", "windows", "Kindesk-Setup.exe",
            "windows-zip", "Kindesk-Windows.zip", "mac-arm", "Kindesk-Mac-AppleSilicon.dmg", "mac-intel",
            "Kindesk-Mac-Intel.dmg");

    private static void redirect(Socket s, String url) {
        try {
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 302 Found\r\nLocation: " + url + "\r\nCache-Control: no-store\r\nContent-Length: 0\r\n"
                    + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
        } catch (IOException ignored) {
            // Gone.
        }
    }

    private static void htmlResponse(Socket s, String body) {
        try {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length
                    + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.write(b);
            out.flush();
        } catch (IOException ignored) {
            // Ignore.
        } finally {
            closeQuietly(s);
        }
    }

    /** Account requests (sign up, sign in, locked box). Answers and closes the connection. */
    private void api(Socket s, InputStream in, String head, String first, String path) {
        try {
            String method = first.split(" ")[0];
            int q = path.indexOf('?');
            String query = q >= 0 ? path.substring(q + 1) : "";
            if (q >= 0) path = path.substring(0, q);
            int length = 0;
            String cl = WebSocket.header(head, "Content-Length");
            if (cl != null) length = Integer.parseInt(cl.trim());
            if (length < 0 || length > KindeskAccounts.MAX_VAULT + 1024) {
                apiResponse(s, new KindeskAccounts.Response(413, "Too much data."));
                return;
            }
            byte[] body = new byte[length];
            int off = 0;
            while (off < length) {
                int n = in.read(body, off, length - off);
                if (n < 0) throw new IOException("cut off");
                off += n;
            }
            String bearer = WebSocket.header(head, "Authorization");
            if (bearer != null && bearer.startsWith("Bearer ")) bearer = bearer.substring(7).trim();
            else bearer = null;
            String who = WebSocket.header(head, "X-Forwarded-For");
            if (who == null) who = String.valueOf(s.getInetAddress());
            who = who.split(",")[0].trim();
            if (path.equals("/api/alert")) {
                String json = "POST".equals(method) ? pro.alert(KindeskAccounts.fields(body), who)
                        : KindeskPro.error("Use POST.");
                apiResponse(s, new KindeskAccounts.Response(200, json, "application/json; charset=utf-8"));
                return;
            }
            if (path.equals("/api/plan") || path.equals("/api/ai")) {
                // Plans and AI: the account (if signed in) and this phone's random id, never the email.
                String userId = accounts.userIdFor(bearer);
                Map<String, String> f = KindeskAccounts.fields(body);
                String device = WebSocket.header(head, "X-Device");
                if (device == null) device = f.get("device");
                if (path.equals("/api/plan")) {
                    admin.appSeen(device, WebSocket.header(head, "X-App"), pro.planOf(userId), userId,
                            KindeskAccounts.fields(query.getBytes(StandardCharsets.UTF_8)).get("u"));
                }
                String json = path.equals("/api/plan") ? pro.planJson(userId, device == null ? "" : device)
                        : "POST".equals(method) ? pro.ai(userId, device, f, who) : KindeskPro.error("Use POST.");
                apiResponse(s, new KindeskAccounts.Response(200, json, "application/json; charset=utf-8"));
                return;
            }
            apiResponse(s, accounts.handle(method, path, bearer, WebSocket.header(head, "X-Base-Version"), body, who));
        } catch (IOException | RuntimeException e) {
            apiResponse(s, new KindeskAccounts.Response(400, "Bad request."));
        }
    }

    private static void apiResponse(Socket s, KindeskAccounts.Response r) {
        try {
            OutputStream out = s.getOutputStream();
            String reason = r.code == 200 ? "OK" : r.code == 404 ? "Not Found" : "Error";
            out.write(("HTTP/1.1 " + r.code + " " + reason + "\r\nContent-Type: " + r.type + "\r\nContent-Length: "
                    + r.body.length + (r.version >= 0 ? "\r\nX-Version: " + r.version : "")
                    + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(r.body);
            out.flush();
        } catch (IOException ignored) {
            // Ignore.
        } finally {
            closeQuietly(s);
        }
    }

    /** Lets iPhones, iPads and computers add Kindesk to the home screen like an app. */
    static final String MANIFEST = "{\"name\":\"Kindesk\",\"short_name\":\"Kindesk\",\"start_url\":\"/web\","
            + "\"display\":\"standalone\",\"background_color\":\"#14112E\",\"theme_color\":\"#7E3BED\","
            + "\"description\":\"Private meetings, screen sharing and remote help\","
            + "\"icons\":[{\"src\":\"/icon-192.png\",\"sizes\":\"192x192\",\"type\":\"image/png\"},"
            + "{\"src\":\"/icon-512.png\",\"sizes\":\"512x512\",\"type\":\"image/png\",\"purpose\":\"any maskable\"}]}";

    static byte[] loadBytes(String name) {
        for (String dir : new String[]{"", "/app/"}) {
            try {
                java.nio.file.Path p = java.nio.file.Paths.get(dir + name);
                if (java.nio.file.Files.isRegularFile(p)) return java.nio.file.Files.readAllBytes(p);
            } catch (IOException | RuntimeException ignored) {
                // Try the next place.
            }
        }
        return new byte[0];
    }

    static String loadText(String name, String fallback) {
        byte[] b = loadBytes(name);
        return b.length == 0 ? fallback : new String(b, StandardCharsets.UTF_8);
    }

    /** The privacy policy (Markdown) as a simple web page, for the Play Store's privacy policy link. */
    static String privacyHtml(String md) {
        StringBuilder out = new StringBuilder("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Kindesk privacy policy</title>"
                + "<style>body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;max-width:760px;margin:0 auto;"
                + "padding:24px;color:#14112E;line-height:1.6}h1,h2{color:#7E3BED}table{border-collapse:collapse}"
                + "td,th{border:1px solid #D8D4EC;padding:6px 10px;text-align:left}code{background:#ECEAF6;padding:1px 4px}"
                + "</style></head><body>");
        boolean list = false;
        boolean table = false;
        for (String raw : md.split("\n")) {
            String line = raw.trim();
            String h = inline(escape(line));
            if (line.startsWith("|")) {
                if (line.matches("\\|[\\s|:-]+\\|")) continue; // the --- row
                if (!table) {
                    out.append("<table>");
                    table = true;
                }
                out.append("<tr>");
                String[] cells = line.substring(1, line.length() - (line.endsWith("|") ? 1 : 0)).split("\\|");
                for (String c : cells) out.append("<td>").append(inline(escape(c.trim()))).append("</td>");
                out.append("</tr>");
                continue;
            } else if (table) {
                out.append("</table>");
                table = false;
            }
            if (line.startsWith("- ")) {
                if (!list) {
                    out.append("<ul>");
                    list = true;
                }
                out.append("<li>").append(inline(escape(line.substring(2)))).append("</li>");
                continue;
            } else if (list && !raw.startsWith("  ")) {
                out.append("</ul>");
                list = false;
            } else if (list) {
                out.append(' ').append(h);
                continue;
            }
            if (line.startsWith("## ")) out.append("<h2>").append(inline(escape(line.substring(3)))).append("</h2>");
            else if (line.startsWith("# ")) out.append("<h1>").append(inline(escape(line.substring(2)))).append("</h1>");
            else if (!line.isEmpty()) out.append("<p>").append(h).append("</p>");
        }
        if (list) out.append("</ul>");
        if (table) out.append("</table>");
        out.append("<p><a href=\"/delete-account\">Delete your Kindesk account</a></p></body></html>");
        return out.toString();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String inline(String s) {
        return s.replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>").replaceAll("`(.+?)`", "<code>$1</code>")
                .replaceAll("\\[(.+?)\\]\\((https?://[^)\\s]+)\\)", "<a href=\"$2\">$1</a>");
    }

    private static void fileResponse(Socket s, String type, byte[] b) {
        try {
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 " + (b.length == 0 ? "404 Not Found" : "200 OK") + "\r\nContent-Type: " + type
                    + "\r\nContent-Length: " + b.length + "\r\nCache-Control: public, max-age=86400"
                    + "\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(b);
            out.flush();
        } catch (IOException ignored) {
            // Ignore.
        } finally {
            closeQuietly(s);
        }
    }

    /** The browser meeting page (web.html), read once at start. */
    static String loadWebPage() {
        String[] places = {System.getenv("KINDESK_WEB"), "web.html", "/app/web.html"};
        for (String p : places) {
            if (p == null || p.isEmpty()) continue;
            try {
                java.nio.file.Path path = java.nio.file.Paths.get(p);
                if (java.nio.file.Files.isRegularFile(path)) {
                    return new String(java.nio.file.Files.readAllBytes(path), StandardCharsets.UTF_8);
                }
            } catch (IOException | RuntimeException ignored) {
                // Try the next place.
            }
        }
        try (InputStream in = KindeskRelay.class.getResourceAsStream("web.html")) {
            if (in != null) {
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                return b.toString("UTF-8");
            }
        } catch (IOException ignored) {
            // Not bundled.
        }
        return "<!DOCTYPE html><p>The browser meeting page is not installed on this server.</p>";
    }

    /** The browser page, with rules that let it use only this server, the camera and the microphone. */
    private static void webResponse(Socket s, String body) {
        try {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length
                    + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff"
                    + "\r\nX-Frame-Options: DENY"
                    + "\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline';"
                    + " img-src 'self' blob: data:; media-src blob:; manifest-src 'self'; connect-src 'self' wss: ws:; base-uri 'none';"
                    + " form-action 'none'; frame-ancestors 'none'"
                    + "\r\nPermissions-Policy: camera=(self), microphone=(self), display-capture=(self)"
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(b);
            out.flush();
        } catch (IOException ignored) {
            // Ignore.
        } finally {
            closeQuietly(s);
        }
    }

    private static void plainResponse(Socket s, String body) {
        try {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: "
                    + b.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(b);
            out.flush();
        } catch (IOException ignored) {
            // Ignore.
        } finally {
            closeQuietly(s);
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // Already closed.
        }
    }
}
