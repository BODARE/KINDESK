package app.kindesk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * A Kindesk account (optional): keeps scheduled meetings and meeting history the same on
 * every device the person signs in on.
 *
 * Private by design:
 * - The email address never leaves this device. The server only gets a one-way number made from it.
 * - The password never leaves this device. The server only gets a "sign-in key" made from it,
 *   and stores that key hashed again with its own salt.
 * - The planner is locked here with a second key made from the password (AES-256-GCM)
 *   before it is uploaded. The server stores a locked box it cannot open.
 * Because of this, a forgotten password cannot be reset: nobody, including Kindesk, can open the box.
 */
final class Account {

    static final int ITERATIONS = 120_000;
    static final int MIN_PASSWORD = 8;
    private static final byte[] MAGIC = {'K', 'D', 'V', '1'};
    private static final SecureRandom RANDOM = new SecureRandom();

    final String server;
    final String email;
    final String userId;
    private volatile String token;
    private final String auth;
    private final byte[] dataKey;
    private final File file;
    volatile long version;
    volatile long lastSync;
    volatile String lastStatus = "";

    private Account(String server, String email, String userId, String token, String auth, byte[] dataKey,
            File file) {
        this.server = server;
        this.email = email;
        this.userId = userId;
        this.token = token;
        this.auth = auth;
        this.dataKey = dataKey;
        this.file = file;
    }

    // ------------------------------------------------------------------ keys (all made on this device)

    static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    static boolean looksLikeEmail(String email) {
        return normalizeEmail(email).matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") && email.length() <= 200;
    }

    /** The one-way account number the server sees instead of the email address. */
    /** The current sign-in token (null if signed out), sent with plan and AI requests. */
    String token() {
        return token;
    }

    static String userIdFor(String email) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return hex(md.digest(("kindesk-user:" + normalizeEmail(email)).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] stretch(String password, String purpose, String email) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(),
                    ("kindesk-" + purpose + ":" + normalizeEmail(email)).getBytes(StandardCharsets.UTF_8),
                    ITERATIONS, 256);
            byte[] k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            spec.clearPassword();
            return k;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ sign up, sign in, sign out

    /** Creates an account. Slow (about a second): call it away from the screen thread. */
    static Account signUp(String server, String email, String password, File folder) throws IOException {
        check(email, password);
        String id = userIdFor(email);
        String auth = hex(stretch(password, "auth", email));
        Reply r = call(server, "POST", "/api/signup", null, form("id", id, "auth", auth), null);
        r.orFail();
        Account a = new Account(server, normalizeEmail(email), id, r.text().trim(), auth,
                stretch(password, "data", email), new File(folder, "kindesk-account.dat"));
        a.save();
        return a;
    }

    /** Signs in to an existing account. Slow (about a second): call it away from the screen thread. */
    static Account signIn(String server, String email, String password, File folder) throws IOException {
        check(email, password);
        String id = userIdFor(email);
        String auth = hex(stretch(password, "auth", email));
        Reply r = call(server, "POST", "/api/login", null, form("id", id, "auth", auth), null);
        r.orFail();
        Account a = new Account(server, normalizeEmail(email), id, r.text().trim(), auth,
                stretch(password, "data", email), new File(folder, "kindesk-account.dat"));
        a.save();
        return a;
    }

    private static void check(String email, String password) throws IOException {
        if (!looksLikeEmail(email)) throw new IOException("Type a valid email address.");
        if (password == null || password.length() < MIN_PASSWORD) {
            throw new IOException("The password needs at least " + MIN_PASSWORD + " characters.");
        }
    }

    /** Signs this device out. Scheduled meetings and history stay on the device. */
    void signOut() {
        try {
            call(server, "POST", "/api/logout", token, new byte[0], null);
        } catch (IOException ignored) {
            // Offline: the server forgets the sign-in after 30 days anyway.
        }
        forget();
    }

    /** Deletes the account and its locked box from the server. Needs the password again. */
    void deleteAccount(String password) throws IOException {
        String auth = hex(stretch(password, "auth", email));
        call(server, "POST", "/api/delete", token, form("id", userId, "auth", auth), null).orFail();
        forget();
    }

    private void forget() {
        Arrays.fill(dataKey, (byte) 0);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    // ------------------------------------------------------------------ keeping devices the same

    /**
     * Downloads the locked box, opens it here, joins it with this device's planner and uploads it
     * again. Returns a short status line. Slow: call it away from the screen thread.
     */
    synchronized String sync(Planner planner) throws IOException {
        for (int attempt = 0; attempt < 3; attempt++) {
            Reply got = authed("GET", null, null);
            got.orFail();
            long serverVersion = got.version;
            if (got.body.length > 0) {
                Planner theirs = Planner.fromBytes(open(got.body));
                planner.merge(theirs);
                Planner.saveShared();
            }
            byte[] locked = lock(planner.toBytes(15));
            Reply put = authed("PUT", locked, String.valueOf(serverVersion));
            if (put.code == 409) continue; // another device saved at the same moment: try again
            put.orFail();
            version = put.version;
            lastSync = System.currentTimeMillis();
            save();
            lastStatus = "Synced " + Planner.when(lastSync);
            return lastStatus;
        }
        throw new IOException("Another device keeps saving. Try again in a moment.");
    }

    /**
     * Calls the locked-box address. If the server has forgotten this sign-in (or, on a free server
     * that was restarted, the whole account), signs in again, or re-creates the account, with the
     * sign-in key kept on this device, so nothing is lost: this device still has all the data.
     */
    private Reply authed(String method, byte[] body, String baseVersion) throws IOException {
        Reply r = call(server, method, "/api/vault", token, body, baseVersion);
        if (r.code != 401) return r;
        Reply login = call(server, "POST", "/api/login", null, form("id", userId, "auth", auth), null);
        if (login.code == 404) {
            login = call(server, "POST", "/api/signup", null, form("id", userId, "auth", auth), null);
        }
        login.orFail();
        token = login.text().trim();
        save();
        return call(server, method, "/api/vault", token, body, baseVersion);
    }

    /**
     * If this device is signed in, syncs in the background. {@code done} (may be null) gets the
     * status line or the problem, on the background thread.
     */
    static void syncSoon(File folder, Planner planner, java.util.function.Consumer<String> done) {
        Account a = load(folder);
        if (a == null) return;
        Thread t = new Thread(() -> {
            String status;
            try {
                status = a.sync(planner);
            } catch (IOException | RuntimeException e) {
                status = "Not synced: " + e.getMessage();
                a.lastStatus = status;
            }
            if (done != null) done.accept(status);
        }, "kindesk-sync");
        t.setDaemon(true);
        t.start();
    }

    byte[] lock(byte[] plain) throws IOException {
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(dataKey, "AES"), new GCMParameterSpec(128, iv));
            c.updateAAD(userId.getBytes(StandardCharsets.US_ASCII));
            byte[] sealed = c.doFinal(plain);
            byte[] out = new byte[4 + 12 + sealed.length];
            System.arraycopy(MAGIC, 0, out, 0, 4);
            System.arraycopy(iv, 0, out, 4, 12);
            System.arraycopy(sealed, 0, out, 16, sealed.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IOException("Could not lock the data.", e);
        }
    }

    byte[] open(byte[] box) throws IOException {
        if (box.length < 16 + 16 || !Arrays.equals(Arrays.copyOf(box, 4), MAGIC)) {
            throw new IOException("The saved data is damaged.");
        }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(dataKey, "AES"),
                    new GCMParameterSpec(128, box, 4, 12));
            c.updateAAD(userId.getBytes(StandardCharsets.US_ASCII));
            return c.doFinal(box, 16, box.length - 16);
        } catch (GeneralSecurityException e) {
            throw new IOException("Could not open the saved data with this password.", e);
        }
    }

    // ------------------------------------------------------------------ remembered sign-in on this device

    /** The account this device is signed in to, or null. */
    static Account load(File folder) {
        File f = new File(folder, "kindesk-account.dat");
        if (!f.exists()) return null;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(Files.readAllBytes(f.toPath())))) {
            if (in.readInt() != 1) return null;
            String server = in.readUTF();
            String email = in.readUTF();
            String id = in.readUTF();
            String token = in.readUTF();
            String auth = in.readUTF();
            byte[] key = new byte[in.readUnsignedByte()];
            in.readFully(key);
            Account a = new Account(server, email, id, token, auth, key, f);
            a.version = in.readLong();
            a.lastSync = in.readLong();
            if (a.lastSync > 0) a.lastStatus = "Synced " + Planner.when(a.lastSync);
            return a;
        } catch (IOException e) {
            return null;
        }
    }

    private void save() throws IOException {
        file.getParentFile().mkdirs();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        out.writeInt(1);
        out.writeUTF(server);
        out.writeUTF(email);
        out.writeUTF(userId);
        out.writeUTF(token);
        out.writeUTF(auth);
        out.writeByte(dataKey.length);
        out.write(dataKey);
        out.writeLong(version);
        out.writeLong(lastSync);
        out.flush();
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream fo = new FileOutputStream(tmp)) {
            fo.write(bos.toByteArray());
        }
        // Only this person can read it (Windows and Linux; Android app files are private already).
        tmp.setReadable(false, false);
        tmp.setReadable(true, true);
        tmp.setWritable(false, false);
        tmp.setWritable(true, true);
        Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    // ------------------------------------------------------------------ talking to the server

    static final class Reply {
        int code;
        byte[] body = new byte[0];
        long version;

        String text() {
            return new String(body, StandardCharsets.UTF_8);
        }

        void orFail() throws IOException {
            if (code >= 200 && code < 300) return;
            String msg = text().trim();
            if (msg.isEmpty() || msg.length() > 300) msg = "The Kindesk server answered " + code + ".";
            throw new IOException(msg);
        }
    }

    static byte[] form(String... kv) {
        StringBuilder sb = new StringBuilder();
        try {
            for (int i = 0; i + 1 < kv.length; i += 2) {
                if (sb.length() > 0) sb.append('&');
                sb.append(kv[i]).append('=').append(URLEncoder.encode(kv[i + 1], "UTF-8"));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    static Reply call(String server, String method, String path, String token, byte[] body, String baseVersion)
            throws IOException {
        String base = server == null || server.trim().isEmpty() ? Room.DEFAULT_SERVER : server.trim();
        if (!base.startsWith("http://") && !base.startsWith("https://")) base = "https://" + base;
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        HttpURLConnection c;
        try {
            c = (HttpURLConnection) new URL(base + path).openConnection();
        } catch (IOException e) {
            throw new IOException("Could not reach the Kindesk server. Check mobile data or Wi-Fi.", e);
        }
        try {
            c.setConnectTimeout(70_000); // a sleeping free server can take a minute to wake up
            c.setReadTimeout(70_000);
            c.setUseCaches(false);
            c.setRequestMethod(method);
            if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            if (baseVersion != null) c.setRequestProperty("X-Base-Version", baseVersion);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", path.equals("/api/vault")
                        ? "application/octet-stream" : "application/x-www-form-urlencoded");
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body);
                }
            }
            Reply r = new Reply();
            r.code = c.getResponseCode();
            String v = c.getHeaderField("X-Version");
            if (v != null) {
                try {
                    r.version = Long.parseLong(v.trim());
                } catch (NumberFormatException ignored) {
                    // No version.
                }
            }
            InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                try (InputStream i = in) {
                    r.body = readAll(i, 3 << 20);
                }
            }
            return r;
        } catch (java.net.UnknownHostException | java.net.ConnectException | java.net.SocketTimeoutException e) {
            throw new IOException("Could not reach the Kindesk server. Check mobile data or Wi-Fi.", e);
        } finally {
            c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > max) throw new IOException("Answer too large");
        }
        return out.toByteArray();
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
        return sb.toString();
    }
}
