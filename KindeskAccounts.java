package app.kindesk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Kindesk accounts on the server (part of the internet server).
 *
 * What the server keeps per account, and nothing more:
 * - a one-way account number made on the phone from the email (the email itself never arrives),
 * - the sign-in key made on the phone from the password, hashed again here with a random salt,
 * - one locked box (scheduled meetings and history) that was locked on the phone; the server has no key to it,
 * - active sign-ins, stored only as hashes, which expire after 90 days.
 * No names, no emails, no IP addresses, no meeting content.
 *
 * Data folder: $KINDESK_DATA (default ./kindesk-data). On a free Render server this folder is
 * wiped when the server restarts; the apps then quietly re-create the account and upload their
 * copy again, because every signed-in device keeps the full data itself.
 */
final class KindeskAccounts {

    static final int MAX_USERS = 50_000;
    static final int MAX_VAULT = 2 * 1024 * 1024;
    static final int SERVER_ITERATIONS = 10_000;
    static final long TOKEN_LIFE = 90L * 24 * 3600_000L;
    static final int MAX_FAILS = 10;           // wrong passwords per account per 15 minutes
    static final int MAX_SIGNUPS_PER_HOUR = 20; // per network address (kept in memory only)

    private static final SecureRandom RANDOM = new SecureRandom();

    static final class User {
        String id;
        byte[] salt;
        byte[] verifier;
        byte[] vault = new byte[0];
        long version;
        long created;
    }

    static final class Response {
        final int code;
        final byte[] body;
        final String type;
        long version = -1;

        Response(int code, String text) {
            this(code, text, "text/plain; charset=utf-8");
        }

        Response(int code, String text, String type) {
            this.code = code;
            this.body = text.getBytes(StandardCharsets.UTF_8);
            this.type = type;
        }

        Response(byte[] bytes, long version) {
            this.code = 200;
            this.body = bytes;
            this.type = "application/octet-stream";
            this.version = version;
        }
    }

    private final Map<String, User> users = new HashMap<>();
    private final Map<String, Object[]> tokens = new HashMap<>(); // hash(token) -> {userId, expires}
    private final Map<String, long[]> fails = new HashMap<>();
    private final Map<String, long[]> signups = new HashMap<>();
    private final File file;

    KindeskAccounts(File folder) {
        folder.mkdirs();
        file = new File(folder, "accounts.bin");
        load();
    }

    static KindeskAccounts fromEnvironment() {
        String dir = System.getenv("KINDESK_DATA");
        return new KindeskAccounts(new File(dir == null || dir.trim().isEmpty() ? "kindesk-data" : dir.trim()));
    }

    /** When each account was made (for the owner's sign-up counts; nothing else about the account). */
    synchronized long[] createdTimes() {
        long[] t = new long[users.size()];
        int i = 0;
        for (User u : users.values()) t[i++] = u.created;
        return t;
    }

    synchronized int userCount() {
        return users.size();
    }

    // ------------------------------------------------------------------ requests

    /** Handles one /api/… request. {@code who} is the caller's network address, used only for rate limits. */
    synchronized Response handle(String method, String path, String bearer, String baseVersion, byte[] body,
            String who) {
        try {
            switch (path) {
                case "/api/signup":
                    return post(method) ? signup(fields(body), who) : notAllowed();
                case "/api/login":
                    return post(method) ? login(fields(body)) : notAllowed();
                case "/api/vault":
                    if ("GET".equals(method)) return getVault(bearer);
                    if ("PUT".equals(method)) return putVault(bearer, baseVersion, body);
                    return notAllowed();
                case "/api/logout":
                    if (!post(method)) return notAllowed();
                    if (bearer != null && tokens.remove(hash(bearer)) != null) save();
                    return new Response(200, "Signed out.");
                case "/api/delete":
                    return post(method) ? delete(bearer, fields(body)) : notAllowed();
                default:
                    return new Response(404, "Not found.");
            }
        } catch (IOException e) {
            return new Response(400, "Bad request.");
        }
    }

    private static boolean post(String method) {
        return "POST".equals(method);
    }

    private static Response notAllowed() {
        return new Response(405, "Not allowed.");
    }

    private Response signup(Map<String, String> f, String who) throws IOException {
        String id = f.get("id");
        String auth = f.get("auth");
        if (!validId(id) || !validId(auth)) return new Response(400, "Bad request.");
        long now = System.currentTimeMillis();
        if (signups.size() > 10_000) signups.clear();
        long[] s = signups.get(who);
        if (s == null || now - s[1] > 3600_000L) {
            s = new long[]{0, now};
            signups.put(who, s);
        }
        if (++s[0] > MAX_SIGNUPS_PER_HOUR) return new Response(429, "Too many new accounts. Try again later.");
        if (users.containsKey(id)) return new Response(409, "An account with this email already exists. Sign in instead.");
        if (users.size() >= MAX_USERS) return new Response(503, "This server is full. Please try again later.");
        User u = new User();
        u.id = id;
        u.salt = new byte[16];
        RANDOM.nextBytes(u.salt);
        u.verifier = verifier(auth, u.salt);
        u.created = now;
        users.put(id, u);
        String token = newToken(id);
        save();
        return new Response(200, token);
    }

    private Response login(Map<String, String> f) throws IOException {
        String id = f.get("id");
        String auth = f.get("auth");
        if (!validId(id) || !validId(auth)) return new Response(400, "Bad request.");
        User u = users.get(id);
        if (u == null) return new Response(404, "No account with this email yet. Create one first.");
        if (!checkPassword(u, auth)) return new Response(403, "Wrong email or password.");
        String token = newToken(id);
        save();
        return new Response(200, token);
    }

    private Response delete(String bearer, Map<String, String> f) throws IOException {
        User u = userFor(bearer);
        if (u == null) return new Response(401, "Please sign in again.");
        if (!checkPassword(u, f.get("auth"))) return new Response(403, "Wrong password.");
        users.remove(u.id);
        Iterator<Map.Entry<String, Object[]>> it = tokens.entrySet().iterator();
        while (it.hasNext()) {
            if (u.id.equals(it.next().getValue()[0])) it.remove();
        }
        save();
        return new Response(200, "Account deleted.");
    }

    private Response getVault(String bearer) {
        User u = userFor(bearer);
        if (u == null) return new Response(401, "Please sign in again.");
        return new Response(u.vault, u.version);
    }

    private Response putVault(String bearer, String baseVersion, byte[] body) throws IOException {
        User u = userFor(bearer);
        if (u == null) return new Response(401, "Please sign in again.");
        if (body.length > MAX_VAULT) return new Response(413, "Too much data to keep. Clear some meeting history.");
        long base;
        try {
            base = Long.parseLong(baseVersion == null ? "-1" : baseVersion.trim());
        } catch (NumberFormatException e) {
            return new Response(400, "Bad request.");
        }
        if (base != u.version) {
            Response r = new Response(409, "Changed on another device.");
            r.version = u.version;
            return r;
        }
        u.vault = body.clone();
        u.version++;
        save();
        Response r = new Response(200, "Saved.");
        r.version = u.version;
        return r;
    }

    // ------------------------------------------------------------------ helpers

    private boolean checkPassword(User u, String auth) {
        if (!validId(auth)) return false;
        long now = System.currentTimeMillis();
        long[] f = fails.get(u.id);
        if (f != null && now - f[1] > 15 * 60_000L) {
            fails.remove(u.id);
            f = null;
        }
        if (f != null && f[0] >= MAX_FAILS) return false;
        boolean ok = MessageDigest.isEqual(verifier(auth, u.salt), u.verifier);
        if (!ok) {
            if (f == null) {
                f = new long[]{0, now};
                fails.put(u.id, f);
            }
            f[0]++;
        }
        return ok;
    }

    private String newToken(String id) {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        String token = Account.hex(b);
        tokens.put(hash(token), new Object[]{id, System.currentTimeMillis() + TOKEN_LIFE});
        return token;
    }

    /** The account number for a sign-in token (null if none or expired), for plans. */
    synchronized String userIdFor(String bearer) {
        User u = userFor(bearer);
        return u == null ? null : u.id;
    }

    private User userFor(String bearer) {
        if (bearer == null || !validId(bearer)) return null;
        String h = hash(bearer);
        Object[] t = tokens.get(h);
        if (t == null) return null;
        if ((Long) t[1] < System.currentTimeMillis()) {
            tokens.remove(h);
            return null;
        }
        return users.get((String) t[0]);
    }

    private static boolean validId(String s) {
        return s != null && s.matches("[0-9a-f]{64}");
    }

    static byte[] verifier(String auth, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(auth.toCharArray(), salt, SERVER_ITERATIONS, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hash(String s) {
        try {
            return Account.hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static Map<String, String> fields(byte[] body) throws IOException {
        Map<String, String> m = new HashMap<>();
        String s = new String(body, StandardCharsets.UTF_8);
        if (s.isEmpty()) return m;
        for (String part : s.split("&")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            try {
                m.put(part.substring(0, eq), URLDecoder.decode(part.substring(eq + 1), "UTF-8"));
            } catch (IllegalArgumentException e) {
                throw new IOException("bad form");
            }
        }
        return m;
    }

    // ------------------------------------------------------------------ saving

    private void load() {
        if (!file.exists()) return;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(Files.readAllBytes(file.toPath())))) {
            if (in.readInt() != 1) return;
            int n = in.readInt();
            for (int i = 0; i < n; i++) {
                User u = new User();
                u.id = in.readUTF();
                u.salt = new byte[16];
                in.readFully(u.salt);
                u.verifier = new byte[32];
                in.readFully(u.verifier);
                u.created = in.readLong();
                u.version = in.readLong();
                u.vault = new byte[in.readInt()];
                in.readFully(u.vault);
                users.put(u.id, u);
            }
            int t = in.readInt();
            long now = System.currentTimeMillis();
            for (int i = 0; i < t; i++) {
                String h = in.readUTF();
                String id = in.readUTF();
                long exp = in.readLong();
                if (exp > now && users.containsKey(id)) tokens.put(h, new Object[]{id, exp});
            }
            System.out.println("Kindesk accounts loaded: " + users.size());
        } catch (IOException e) {
            System.out.println("Kindesk accounts file could not be read: " + e.getMessage());
        }
    }

    private void save() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        out.writeInt(1);
        out.writeInt(users.size());
        for (User u : users.values()) {
            out.writeUTF(u.id);
            out.write(u.salt);
            out.write(u.verifier);
            out.writeLong(u.created);
            out.writeLong(u.version);
            out.writeInt(u.vault.length);
            out.write(u.vault);
        }
        long now = System.currentTimeMillis();
        int live = 0;
        for (Object[] t : tokens.values()) {
            if ((Long) t[1] > now) live++;
        }
        out.writeInt(live);
        for (Map.Entry<String, Object[]> e : tokens.entrySet()) {
            if ((Long) e.getValue()[1] <= now) continue;
            out.writeUTF(e.getKey());
            out.writeUTF((String) e.getValue()[0]);
            out.writeLong((Long) e.getValue()[1]);
        }
        out.flush();
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream fo = new FileOutputStream(tmp)) {
            fo.write(bos.toByteArray());
            fo.getFD().sync();
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
