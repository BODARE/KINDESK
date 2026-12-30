package app.kindesk;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Private owner dashboard at /admin. Shows only counts and sizes: never room codes, names, addresses,
 * screens, voices or messages. Turned off unless KINDESK_ADMIN_KEY (12+ characters) is set on the server.
 */
final class KindeskAdmin {

    static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long SESSION_LIFE = 12L * 3600_000L;
    private static final long FAIL_WINDOW = 15L * 60_000L;

    /** What the relay can tell us about one open meeting: people in it and when it started. */
    static final class Live {
        final int people;
        final long started;

        Live(int people, long started) {
            this.people = people;
            this.started = started;
        }
    }

    private final byte[] keyHash;
    private final File file;
    private final long startedAt = System.currentTimeMillis();
    private final AtomicLong roomsStarted = new AtomicLong();
    private final AtomicLong joins = new AtomicLong();
    private final AtomicLong busy = new AtomicLong();
    private volatile long peak;
    private volatile long peakAt;
    private long lastBytes;

    // day "2026-12-16" -> {meetings, joins, peak people, bytes}
    private final TreeMap<String, long[]> days = new TreeMap<>();
    // hour start millis -> {peak people, bytes}
    private final TreeMap<Long, long[]> hours = new TreeMap<>();

    private final Map<String, Long> sessions = new ConcurrentHashMap<>();
    private final Map<String, long[]> fails = new HashMap<>();
    private long[] allFails = {0, 0};

    private LongSupplier online = () -> 0;
    private LongSupplier bytesOut = () -> 0;
    private Supplier<List<Live>> live = ArrayList::new;
    private Supplier<long[]> accountTimes = () -> new long[0];

    KindeskAdmin(String key, File folder) {
        keyHash = key == null || key.trim().length() < 12 ? null : sha(key.trim());
        file = folder == null ? null : new File(folder, "admin-stats.properties");
        installFile = folder == null ? null : new File(folder, "installs.tsv");
        grantFile = folder == null ? null : new File(folder, "grants.tsv");
        useFile = folder == null ? null : new File(folder, "usage-by-app.tsv");
        payFile = folder == null ? null : new File(folder, "transactions.tsv");
        siteFile = folder == null ? null : new File(folder, "site.properties");
        loadSite();
        load();
        loadInstalls();
        loadGrants();
        loadUses();
        loadPayments();
    }

    static KindeskAdmin fromEnvironment() {
        String dir = System.getenv("KINDESK_DATA");
        File folder = new File(dir == null || dir.trim().isEmpty() ? "kindesk-data" : dir.trim());
        folder.mkdirs();
        return new KindeskAdmin(System.getenv("KINDESK_ADMIN_KEY"), folder);
    }

    /** Gives an account (by email) a plan for some days: set by the relay. */
    interface Granter {
        String grant(String email, String plan, int days);
    }

    private volatile Granter granter;
    private Supplier<String> proStats = () -> "{}";
    /** Plans the owner gave from this panel: {email, plan, givenAt, until}. Only the owner sees this. */
    private final List<String[]> grants = new ArrayList<>();
    private File grantFile;

    void proStats(Supplier<String> s) {
        proStats = s;
    }

    // Transactions: every payment or plan you record here, newest last. {at, email, plan, days, amount, method, note}
    private final List<String[]> payments = new ArrayList<>();
    private File payFile;

    private static String field(String s, int max) {
        if (s == null) return "";
        s = s.replaceAll("[\\t\\n\\r\"\\\\<>]", " ").trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    private synchronized void logPayment(String email, String plan, int days, long amount, String method, String note) {
        String[] p = {Long.toString(System.currentTimeMillis()), field(email.trim().toLowerCase(java.util.Locale.ROOT), 120),
                plan, Integer.toString(days), Long.toString(amount), field(method, 20), field(note, 120)};
        payments.add(p);
        if (payFile == null) return;
        try (OutputStream out = new FileOutputStream(payFile, true)) {
            out.write((String.join("\t", p) + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // Kept in memory.
        }
    }

    private void loadPayments() {
        if (payFile == null || !payFile.exists()) return;
        try {
            for (String line : new String(java.nio.file.Files.readAllBytes(payFile.toPath()), StandardCharsets.UTF_8)
                    .split("\n")) {
                String[] p = line.split("\t", -1);
                if (p.length == 7) payments.add(p);
            }
        } catch (IOException ignored) {
            // Start empty.
        }
    }

    private void paymentsJson(StringBuilder j) {
        String month = LocalDate.now(ZONE).toString().substring(0, 7);
        long monthTotal = 0, allTotal = 0;
        int monthCount = 0;
        for (String[] p : payments) {
            long amt = Long.parseLong(p[4]);
            allTotal += amt;
            if (Instant.ofEpochMilli(Long.parseLong(p[0])).atZone(ZONE).toLocalDate().toString().startsWith(month)) {
                monthTotal += amt;
                if (amt > 0) monthCount++;
            }
        }
        j.append(",\"money\":{\"month\":").append(monthTotal).append(",\"monthCount\":").append(monthCount)
                .append(",\"all\":").append(allTotal).append(",\"count\":").append(payments.size()).append(",\"list\":[");
        for (int i = payments.size() - 1, n = 0; i >= 0 && n < 100; i--, n++) {
            String[] p = payments.get(i);
            j.append(n > 0 ? "," : "").append("{\"at\":").append(p[0]).append(",\"email\":\"").append(p[1])
                    .append("\",\"plan\":\"").append(p[2]).append("\",\"days\":").append(p[3]).append(",\"amount\":")
                    .append(p[4]).append(",\"method\":\"").append(p[5]).append("\",\"note\":\"").append(p[6]).append("\"}");
        }
        j.append("]}");
    }

    private synchronized void logGrant(String email, String plan, int days) {
        String e = email.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9@._+-]", "");
        long now = System.currentTimeMillis();
        grants.removeIf(g -> g[0].equals(e)); // one line per customer: the latest plan
        String uid = "";
        try {
            uid = userIdOf.apply(e);
        } catch (RuntimeException ignored) {
            // No id.
        }
        grants.add(new String[] {e, plan, Long.toString(now), Long.toString(now + days * 86_400_000L), uid});
        if (grantFile == null) return;
        StringBuilder b = new StringBuilder();
        for (String[] g : grants) b.append(String.join("\t", g)).append('\n');
        try (OutputStream out = new FileOutputStream(grantFile)) {
            out.write(b.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // Kept in memory.
        }
    }

    private void loadGrants() {
        if (grantFile == null || !grantFile.exists()) return;
        try {
            for (String line : new String(java.nio.file.Files.readAllBytes(grantFile.toPath()), StandardCharsets.UTF_8)
                    .split("\n")) {
                String[] g = line.split("\t");
                if (g.length == 4) grants.add(new String[] {g[0], g[1], g[2], g[3], ""});
                else if (g.length == 5) grants.add(g);
            }
        } catch (IOException ignored) {
            // Start empty.
        }
    }

    void granter(Granter g) {
        granter = g;
    }

    void connect(LongSupplier online, LongSupplier bytesOut, Supplier<List<Live>> live, Supplier<long[]> accountTimes) {
        this.online = online;
        this.bytesOut = bytesOut;
        this.live = live;
        this.accountTimes = accountTimes;
        lastBytes = bytesOut.getAsLong();
    }

    boolean enabled() {
        return keyHash != null;
    }

    // ------------------------------------------------------------------ counting (called by the relay)

    void meetingStarted() {
        roomsStarted.incrementAndGet();
        synchronized (this) {
            today()[0]++;
        }
    }

    void personJoined() {
        joins.incrementAndGet();
        synchronized (this) {
            today()[1]++;
        }
        sample();
    }

    void refusedBusy() {
        busy.incrementAndGet();
    }

    // ------------------------------------------------------------------ installs (anonymous)

    /*
     * Each installed app has a random id made on the phone (it means nothing outside Kindesk). The server keeps
     * only a hash of that id, when it was first and last seen, and the app version, platform, OS version, phone
     * brand and app language. No names, numbers, emails or locations.
     */
    private final Map<String, String[]> installs = new HashMap<>(); // hash -> {first, last, platform, version, os, brand, lang}
    private final TreeMap<String, Long> activePerDay = new TreeMap<>(); // day -> distinct apps opened that day
    private File installFile;
    private boolean installsChanged;

    private static String clean(String s, int max) {
        if (s == null) return "";
        s = s.replaceAll("[^A-Za-z0-9 ._()+-]", "").trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** An installed app opened (or checked its plan). Called by the relay for /api/plan. */
    // What each app did (numbers only): minutes by kind, tool counts, minutes per day, opens.
    static final class Use {
        String user = "";
        long opens;
        final TreeMap<String, Long> counts = new TreeMap<>();
        final TreeMap<String, Long> days = new TreeMap<>();
    }

    private final Map<String, Use> uses = new HashMap<>();
    private File useFile;
    private java.util.function.Function<String, String> userIdOf = e -> "";

    void userIdOf(java.util.function.Function<String, String> f) {
        userIdOf = f;
    }

    synchronized void appSeen(String device, String app, String plan, String userId, String usage) {
        appSeen(device, app, plan, userId != null);
        if (device == null || device.length() < 8 || device.length() > 100) return;
        String id = hex(sha("kindesk-install:" + device)).substring(0, 32);
        if (!installs.containsKey(id)) return;
        Use u = uses.computeIfAbsent(id, k -> new Use());
        u.opens++;
        if (userId != null) u.user = userId;
        if (usage != null && usage.length() < 2000) {
            String today = LocalDate.now(ZONE).toString();
            int n = 0;
            for (String pair : usage.split(",")) {
                int eq = pair.indexOf('=');
                if (eq < 0 || ++n > 40) continue;
                String k = pair.substring(0, eq);
                if (!k.matches("[mf]\\.[a-z_]{1,24}")) continue;
                long v;
                try {
                    v = Long.parseLong(pair.substring(eq + 1));
                } catch (NumberFormatException e) {
                    continue;
                }
                if (v <= 0 || v > 100_000) continue;
                u.counts.merge(k, v, Long::sum);
                if (k.startsWith("m.")) u.days.merge(today, v, Long::sum);
            }
            while (u.days.size() > 30) u.days.pollFirstEntry();
        }
        installsChanged = true;
    }

    static final String[] PROBLEMS = {"c_setup", "c_stopped", "c_stopped_mid", "c_noshare", "c_refused", "c_call",
            "c_private"};

    /**
     * Owner panel, Phones tab: how remote help goes on each phone brand and model, from the counts apps send
     * (help asked, worked, and where it stopped). Only phones that got a help request are listed.
     */
    synchronized String phonesJson() {
        Map<String, long[]> brands = new TreeMap<>();
        Map<String, long[]> models = new TreeMap<>();
        String[] keys = {"c_ask", "c_worked", "c_setup", "c_stopped", "c_stopped_mid", "c_noshare", "c_refused",
                "c_call", "c_private", "c_tapfix", "c_gcancel", "c_stop_battery"};
        for (Map.Entry<String, String[]> e : installs.entrySet()) {
            Use u = uses.get(e.getKey());
            if (u == null || u.counts.getOrDefault("f.c_ask", 0L) == 0) continue;
            String[] v = e.getValue();
            String brand = v[5] == null || v[5].isEmpty() ? "unknown" : v[5].toLowerCase(java.util.Locale.ROOT);
            String model = brand + " " + (v.length > 9 && v[9] != null && !v[9].isEmpty() ? v[9] : "?")
                    + " \u00b7 Android " + (v[4].isEmpty() ? "?" : v[4]);
            long[] b = brands.computeIfAbsent(brand, k -> new long[keys.length + 1]);
            long[] m = models.computeIfAbsent(model, k -> new long[keys.length + 1]);
            b[keys.length]++;
            m[keys.length]++;
            for (int i = 0; i < keys.length; i++) {
                long n = u.counts.getOrDefault("f." + keys[i], 0L);
                b[i] += n;
                m[i] += n;
            }
        }
        StringBuilder j = new StringBuilder("{\"keys\":[");
        for (int i = 0; i < keys.length; i++) j.append(i > 0 ? "," : "").append('"').append(keys[i]).append('"');
        j.append(",\"phones\"],\"brands\":");
        rows(j, brands, 100);
        j.append(",\"models\":");
        rows(j, models, 200);
        return j.append('}').toString();
    }

    private static void rows(StringBuilder j, Map<String, long[]> m, int max) {
        List<Map.Entry<String, long[]>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
        j.append('[');
        for (int i = 0; i < Math.min(max, l.size()); i++) {
            j.append(i > 0 ? "," : "").append("{\"name\":\"").append(l.get(i).getKey()).append("\",\"n\":[");
            long[] v = l.get(i).getValue();
            for (int k = 0; k < v.length; k++) j.append(k > 0 ? "," : "").append(v[k]);
            j.append("]}");
        }
        j.append(']');
    }

    /** Owner panel: the apps seen most recently, with what each one did. */
    synchronized String usersJson() {
        List<Map.Entry<String, String[]>> all = new ArrayList<>(installs.entrySet());
        all.sort((a, b) -> Long.compare(Long.parseLong(b.getValue()[1]), Long.parseLong(a.getValue()[1])));
        Map<String, String> emailOf = new HashMap<>();
        for (String[] g : grants) if (g.length > 4 && !g[4].isEmpty()) emailOf.put(g[4], g[0]);
        LocalDate today = LocalDate.now(ZONE);
        StringBuilder j = new StringBuilder("[");
        for (int i = 0; i < Math.min(300, all.size()); i++) {
            String id = all.get(i).getKey();
            String[] v = all.get(i).getValue();
            Use u = uses.get(id);
            long minutes = 0;
            StringBuilder c = new StringBuilder();
            if (u != null) {
                for (Map.Entry<String, Long> e : u.counts.entrySet()) {
                    if (e.getKey().startsWith("m.")) minutes += e.getValue();
                    c.append(c.length() > 0 ? "," : "").append('"').append(e.getKey()).append("\":").append(e.getValue());
                }
            }
            String email = u == null || u.user.isEmpty() ? null : emailOf.get(u.user);
            j.append(i > 0 ? "," : "").append("{\"id\":\"").append(id.substring(0, 6).toUpperCase(java.util.Locale.ROOT))
                    .append("\",\"platform\":\"").append(v[2]).append("\",\"version\":\"").append(v[3])
                    .append("\",\"os\":\"").append(v[4]).append("\",\"brand\":\"").append(v[5])
                    .append("\",\"model\":\"").append(v.length > 9 && v[9] != null ? v[9] : "")
                    .append("\",\"lang\":\"").append(v[6]).append("\",\"plan\":\"").append(v.length > 7 ? v[7] : "free")
                    .append("\",\"signed\":").append(v.length > 8 && "1".equals(v[8])).append(",\"first\":").append(v[0])
                    .append(",\"last\":").append(v[1]).append(",\"opens\":").append(u == null ? 0 : u.opens)
                    .append(",\"minutes\":").append(minutes).append(",\"email\":")
                    .append(email == null ? "null" : "\"" + email + "\"").append(",\"counts\":{").append(c)
                    .append("},\"days\":[");
            for (int d = 13; d >= 0; d--) {
                String k = today.minusDays(d).toString();
                j.append(d < 13 ? "," : "").append(u == null ? 0 : u.days.getOrDefault(k, 0L));
            }
            j.append("]}");
        }
        return j.append(']').toString();
    }

    private void loadUses() {
        if (useFile == null || !useFile.exists()) return;
        try {
            for (String line : new String(java.nio.file.Files.readAllBytes(useFile.toPath()), StandardCharsets.UTF_8)
                    .split("\n")) {
                String[] f = line.split("\t", -1);
                if (f.length != 5) continue;
                Use u = new Use();
                u.user = f[1];
                u.opens = Long.parseLong(f[2]);
                for (String kv : f[3].split(";")) {
                    int c = kv.indexOf(':');
                    if (c > 0) u.counts.put(kv.substring(0, c), Long.parseLong(kv.substring(c + 1)));
                }
                for (String kv : f[4].split(";")) {
                    int c = kv.lastIndexOf(':');
                    if (c > 0) u.days.put(kv.substring(0, c), Long.parseLong(kv.substring(c + 1)));
                }
                uses.put(f[0], u);
            }
        } catch (IOException | RuntimeException ignored) {
            // Start from what was read.
        }
    }

    private void saveUses() {
        if (useFile == null) return;
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Use> e : uses.entrySet()) {
            Use u = e.getValue();
            StringBuilder c = new StringBuilder();
            for (Map.Entry<String, Long> x : u.counts.entrySet()) c.append(c.length() > 0 ? ";" : "").append(x.getKey()).append(':').append(x.getValue());
            StringBuilder d = new StringBuilder();
            for (Map.Entry<String, Long> x : u.days.entrySet()) d.append(d.length() > 0 ? ";" : "").append(x.getKey()).append(':').append(x.getValue());
            b.append(e.getKey()).append('\t').append(u.user).append('\t').append(u.opens).append('\t').append(c).append('\t')
                    .append(d).append('\n');
        }
        File tmp = new File(useFile.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(b.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(useFile)) tmp.delete();
    }

    synchronized void appSeen(String device, String app, String plan, boolean signedIn) {
        if (device == null || device.length() < 8 || device.length() > 100) return;
        String id = hex(sha("kindesk-install:" + device)).substring(0, 32);
        String[] f = app == null ? new String[0] : app.split("\\|", -1);
        String platform = clean(f.length > 0 ? f[0] : "", 12).toLowerCase(java.util.Locale.ROOT);
        if (platform.isEmpty()) platform = "android";
        long now = System.currentTimeMillis();
        String today = LocalDate.now(ZONE).toString();
        String[] v = installs.get(id);
        if (v == null) {
            if (installs.size() >= 500_000) return;
            v = new String[] {Long.toString(now), "0", platform, "", "", "", "", "free", "0"};
            installs.put(id, v);
        }
        if (v.length < 9) {
            v = Arrays.copyOf(v, 9);
            v[7] = "free";
            v[8] = "0";
            installs.put(id, v);
        }
        v[7] = plan == null ? "free" : clean(plan, 12);
        v[8] = signedIn ? "1" : "0";
        String lastDay = Instant.ofEpochMilli(Long.parseLong(v[1])).atZone(ZONE).toLocalDate().toString();
        if (!today.equals(lastDay)) activePerDay.merge(today, 1L, Long::sum);
        v[1] = Long.toString(now);
        v[2] = platform;
        if (f.length > 1) v[3] = clean(f[1], 20);
        if (f.length > 2) v[4] = clean(f[2], 40);
        if (f.length > 3) v[5] = clean(f[3], 24);
        if (f.length > 4) v[6] = clean(f[4], 8);
        if (f.length > 5) {
            if (v.length < 10) {
                v = Arrays.copyOf(v, 10);
                installs.put(id, v);
            }
            v[9] = clean(f[5], 32);
        }
        while (activePerDay.size() > 90) activePerDay.pollFirstEntry();
        installsChanged = true;
    }

    private static List<Map.Entry<String, Integer>> top(Map<String, Integer> m, int n) {
        List<Map.Entry<String, Integer>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> b.getValue() - a.getValue());
        return l.subList(0, Math.min(n, l.size()));
    }

    private static void list(StringBuilder j, String name, Map<String, Integer> m) {
        j.append(",\"").append(name).append("\":[");
        boolean first = true;
        for (Map.Entry<String, Integer> e : top(m, 8)) {
            j.append(first ? "" : ",").append("[\"").append(e.getKey().isEmpty() ? "unknown" : e.getKey()).append("\",")
                    .append(e.getValue()).append(']');
            first = false;
        }
        j.append(']');
    }

    // ------------------------------------------------------------------ website: downloads and visits

    private final File siteFile;
    private final java.util.Properties site = new java.util.Properties();

    private void loadSite() {
        if (siteFile == null || !siteFile.exists()) return;
        try (FileInputStream in = new FileInputStream(siteFile)) {
            site.load(in);
        } catch (IOException ignored) {
            // Start from zero.
        }
    }

    /** Counts a download click or a page visit (no IP, no cookie): total and per day, 90 days kept. */
    synchronized void siteHit(String what) {
        String day = LocalDate.now(ZONE).toString();
        for (String k : new String[] {what, day + "." + what}) {
            site.setProperty(k, String.valueOf(Long.parseLong(site.getProperty(k, "0")) + 1));
        }
        String cut = LocalDate.now(ZONE).minusDays(90).toString();
        for (String k : site.stringPropertyNames()) {
            if (k.length() > 11 && k.charAt(4) == '-' && k.substring(0, 10).compareTo(cut) < 0) site.remove(k);
        }
        if (siteFile == null) return;
        try (FileOutputStream out = new FileOutputStream(siteFile)) {
            site.store(out, "Kindesk website counts");
        } catch (IOException ignored) {
            // Counted in memory.
        }
    }

    private long siteCount(String k) {
        try {
            return Long.parseLong(site.getProperty(k, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void siteJson(StringBuilder j) {
        String day = LocalDate.now(ZONE).toString();
        String[] keys = {"dl.android", "dl.windows", "dl.windows-zip", "dl.mac-arm", "dl.mac-intel", "visit.download",
                "visit.web"};
        j.append(",\"site\":{");
        for (int i = 0; i < keys.length; i++) {
            j.append(i > 0 ? "," : "").append('"').append(keys[i]).append("\":[").append(siteCount(keys[i])).append(',')
                    .append(siteCount(day + "." + keys[i])).append(']');
        }
        j.append('}');
    }

    private void installsJson(StringBuilder j, long now) {
        LocalDate today = LocalDate.now(ZONE);
        long dayStart = today.atStartOfDay(ZONE).toInstant().toEpochMilli();
        int mac = 0, web = 0;
        int total = 0, android = 0, windows = 0, newToday = 0, new7 = 0, dau = 0, wau = 0, mau = 0, gone = 0;
        Map<String, Integer> newPerDay = new HashMap<>();
        Map<String, Integer> versions = new HashMap<>(), brands = new HashMap<>(), oses = new HashMap<>(),
                langs = new HashMap<>(), planUse = new HashMap<>();
        int signed = 0;
        for (String[] v : installs.values()) {
            long first = Long.parseLong(v[0]);
            long last = Long.parseLong(v[1]);
            total++;
            if ("windows".equals(v[2])) windows++;
            else if ("mac".equals(v[2])) mac++;
            else if ("web".equals(v[2])) web++;
            else android++;
            if (first >= dayStart) newToday++;
            if (now - first < 7 * 86400_000L) new7++;
            if (last >= dayStart) dau++;
            if (now - last < 7 * 86400_000L) wau++;
            if (now - last < 30 * 86400_000L) {
                mau++;
                versions.merge(v[3], 1, Integer::sum);
                brands.merge(v[5], 1, Integer::sum);
                oses.merge(v[4].isEmpty() ? "" : ("android".equals(v[2]) ? "Android " : "") + v[4], 1, Integer::sum);
                langs.merge(v[6], 1, Integer::sum);
                planUse.merge(v.length > 7 && v[7] != null ? v[7] : "free", 1, Integer::sum);
                if (v.length > 8 && "1".equals(v[8])) signed++;
            } else {
                gone++;
            }
            newPerDay.merge(Instant.ofEpochMilli(first).atZone(ZONE).toLocalDate().toString(), 1, Integer::sum);
        }
        j.append(",\"installs\":{\"total\":").append(total).append(",\"android\":").append(android)
                .append(",\"windows\":").append(windows).append(",\"mac\":").append(mac).append(",\"web\":").append(web)
                .append(",\"newToday\":").append(newToday)
                .append(",\"new7\":").append(new7).append(",\"dau\":").append(dau).append(",\"wau\":").append(wau)
                .append(",\"mau\":").append(mau).append(",\"quiet30\":").append(gone).append(",\"days\":[");
        for (int i = 13; i >= 0; i--) {
            String k = today.minusDays(i).toString();
            j.append(i < 13 ? "," : "").append("{\"d\":\"").append(k).append("\",\"new\":")
                    .append(newPerDay.getOrDefault(k, 0)).append(",\"active\":").append(activePerDay.getOrDefault(k, 0L))
                    .append('}');
        }
        j.append(']');
        list(j, "versions", versions);
        list(j, "brands", brands);
        list(j, "os", oses);
        list(j, "langs", langs);
        list(j, "plans", planUse);
        j.append(",\"signedIn\":").append(signed).append('}');
        paymentsJson(j);
        j.append(",\"pro\":").append(proStats.get());
        j.append(",\"grants\":[");
        boolean first = true;
        for (int i = grants.size() - 1, n = 0; i >= 0 && n < 50; i--, n++) {
            String[] g = grants.get(i);
            long until = Long.parseLong(g[3]);
            j.append(first ? "" : ",").append("{\"email\":\"").append(g[0]).append("\",\"plan\":\"").append(g[1])
                    .append("\",\"at\":").append(g[2]).append(",\"until\":").append(until).append(",\"active\":")
                    .append(until > now && !"free".equals(g[1])).append('}');
            first = false;
        }
        j.append(']');
    }

    private void loadInstalls() {
        if (installFile == null || !installFile.exists()) return;
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                new FileInputStream(installFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] f = line.split("\t", -1);
                if (f.length >= 9 && f.length <= 14 && "i".equals(f[0])) {
                    installs.put(f[1], Arrays.copyOfRange(f, 2, f.length));
                } else if (f.length == 3 && "a".equals(f[0])) {
                    activePerDay.put(f[1], Long.parseLong(f[2]));
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Start from what was read.
        }
    }

    private void saveInstalls() {
        if (installFile == null || !installsChanged) return;
        saveUses();
        File tmp = new File(installFile.getPath() + ".tmp");
        try (java.io.Writer w = new java.io.BufferedWriter(new java.io.OutputStreamWriter(new FileOutputStream(tmp),
                StandardCharsets.UTF_8))) {
            for (Map.Entry<String, String[]> e : installs.entrySet()) {
                w.write("i\t" + e.getKey() + "\t" + String.join("\t", e.getValue()) + "\n");
            }
            for (Map.Entry<String, Long> e : activePerDay.entrySet()) w.write("a\t" + e.getKey() + "\t" + e.getValue() + "\n");
        } catch (IOException e) {
            return;
        }
        if (tmp.renameTo(installFile)) installsChanged = false;
        else tmp.delete();
    }

    /** Called every few seconds: people online now, and data sent since the last call. */
    synchronized void sample() {
        long now = System.currentTimeMillis();
        long people = online.getAsLong();
        long b = bytesOut.getAsLong();
        long delta = Math.max(0, b - lastBytes);
        lastBytes = b;
        if (people > peak) {
            peak = people;
            peakAt = now;
        }
        long[] d = today();
        d[2] = Math.max(d[2], people);
        d[3] += delta;
        long hour = now - now % 3600_000L;
        long[] h = hours.computeIfAbsent(hour, k -> new long[2]);
        h[0] = Math.max(h[0], people);
        h[1] += delta;
        while (hours.size() > 24) hours.pollFirstEntry();
        while (days.size() > 60) days.pollFirstEntry();
    }

    private long[] today() {
        return days.computeIfAbsent(LocalDate.now(ZONE).toString(), k -> new long[4]);
    }

    // ------------------------------------------------------------------ saving (only works where the disk is kept)

    synchronized void save() {
        saveInstalls();
        if (file == null) return;
        Properties p = new Properties();
        for (Map.Entry<String, long[]> e : days.entrySet()) {
            long[] v = e.getValue();
            p.setProperty("day." + e.getKey(), v[0] + "," + v[1] + "," + v[2] + "," + v[3]);
        }
        p.setProperty("peak", Long.toString(peak));
        p.setProperty("peakAt", Long.toString(peakAt));
        File tmp = new File(file.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            p.store(out, "Kindesk owner counts");
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(file)) tmp.delete();
    }

    private void load() {
        if (file == null || !file.exists()) return;
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(file)) {
            p.load(in);
        } catch (IOException e) {
            return;
        }
        for (String k : p.stringPropertyNames()) {
            if (!k.startsWith("day.")) continue;
            String[] v = p.getProperty(k).split(",");
            if (v.length != 4) continue;
            try {
                days.put(k.substring(4), new long[] {Long.parseLong(v[0]), Long.parseLong(v[1]),
                        Long.parseLong(v[2]), Long.parseLong(v[3])});
            } catch (NumberFormatException ignored) {
                // Skip a broken line.
            }
        }
        try {
            peak = Long.parseLong(p.getProperty("peak", "0"));
            peakAt = Long.parseLong(p.getProperty("peakAt", "0"));
        } catch (NumberFormatException ignored) {
            // Keep zero.
        }
    }

    // ------------------------------------------------------------------ web

    /** Handles everything under /admin. Always answers and closes the socket. */
    void handle(Socket s, InputStream in, String head, String first, String path, String who) {
        try {
            String method = first.split(" ")[0];
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            if (!enabled()) {
                page(s, 200, OFF_PAGE, null);
                return;
            }
            if (path.equals("/admin/login")) {
                if (!"POST".equals(method)) {
                    redirect(s, "/admin", null);
                    return;
                }
                login(s, in, head, who);
                return;
            }
            String session = sessionOf(head);
            if (path.equals("/admin/logout")) {
                if (session != null) sessions.remove(hex(sha(session)));
                redirect(s, "/admin", "kd_admin=; Path=/admin; Max-Age=0; HttpOnly; Secure; SameSite=Strict");
                return;
            }
            boolean ok = valid(session);
            if (path.equals("/admin/grant")) {
                if (!ok || !"POST".equals(method) || granter == null) {
                    send(s, 401, "application/json", "{\"error\":\"signed out\"}", null);
                    return;
                }
                String cl = WebSocket.header(head, "Content-Length");
                int length = cl == null ? 0 : Integer.parseInt(cl.trim());
                if (length < 0 || length > 2048) {
                    send(s, 413, "application/json", "{\"error\":\"too big\"}", null);
                    return;
                }
                byte[] body = new byte[length];
                int off = 0;
                while (off < length) {
                    int n = in.read(body, off, length - off);
                    if (n < 0) throw new IOException("cut off");
                    off += n;
                }
                Map<String, String> f = new HashMap<>();
                for (String part : new String(body, StandardCharsets.UTF_8).split("&")) {
                    int eq = part.indexOf('=');
                    if (eq > 0) f.put(part.substring(0, eq), URLDecoder.decode(part.substring(eq + 1), "UTF-8"));
                }
                int days;
                try {
                    days = Math.max(1, Math.min(3650, Integer.parseInt(f.getOrDefault("days", "30").trim())));
                } catch (NumberFormatException e) {
                    days = 30;
                }
                String msg = granter.grant(f.getOrDefault("email", ""), f.getOrDefault("plan", "free"), days);
                if (msg.startsWith("Done") || msg.startsWith("Plan removed")) {
                    logGrant(f.getOrDefault("email", ""), f.getOrDefault("plan", "free"), days);
                    long amount = 0;
                    try {
                        amount = Math.max(0, Math.min(100_000_000L, Math.round(Double.parseDouble(
                                f.getOrDefault("amount", "0").trim()))));
                    } catch (NumberFormatException ignored) {
                        // 0.
                    }
                    logPayment(f.getOrDefault("email", ""), f.getOrDefault("plan", "free"), days, amount,
                            f.getOrDefault("method", amount > 0 ? "UPI" : "Gift"), f.getOrDefault("note", ""));
                }
                send(s, 200, "application/json", "{\"message\":\"" + msg.replace("\"", "'") + "\"}", null);
                return;
            }
            if (path.equals("/admin/phones")) {
                if (!ok) {
                    send(s, 401, "application/json", "{\"error\":\"signed out\"}", null);
                    return;
                }
                send(s, 200, "application/json", phonesJson(), null);
                return;
            }
            if (path.equals("/admin/users")) {
                if (!ok) {
                    send(s, 401, "application/json", "{\"error\":\"signed out\"}", null);
                    return;
                }
                send(s, 200, "application/json", usersJson(), null);
                return;
            }
            if (path.equals("/admin/data")) {
                if (!ok) {
                    send(s, 401, "application/json", "{\"error\":\"signed out\"}", null);
                    return;
                }
                send(s, 200, "application/json", json(), null);
                return;
            }
            page(s, 200, ok ? DASHBOARD : loginPage(""), null);
        } catch (IOException | RuntimeException e) {
            closeQuietly(s);
        }
    }

    private void login(Socket s, InputStream in, String head, String who) throws IOException {
        long now = System.currentTimeMillis();
        synchronized (fails) {
            if (now - allFails[1] > FAIL_WINDOW) allFails = new long[] {0, now};
            long[] f = fails.get(who);
            if (f != null && now - f[1] > FAIL_WINDOW) {
                fails.remove(who);
                f = null;
            }
            if ((f != null && f[0] >= 5) || allFails[0] >= 30) {
                page(s, 429, loginPage("Too many wrong tries. Wait 15 minutes."), null);
                return;
            }
        }
        String cl = WebSocket.header(head, "Content-Length");
        int length = cl == null ? 0 : Integer.parseInt(cl.trim());
        if (length < 0 || length > 1024) {
            page(s, 413, loginPage("Bad request."), null);
            return;
        }
        byte[] body = new byte[length];
        int off = 0;
        while (off < length) {
            int n = in.read(body, off, length - off);
            if (n < 0) throw new IOException("cut off");
            off += n;
        }
        String key = "";
        for (String part : new String(body, StandardCharsets.UTF_8).split("&")) {
            if (part.startsWith("key=")) key = URLDecoder.decode(part.substring(4), "UTF-8").trim();
        }
        if (!MessageDigest.isEqual(sha(key), keyHash)) {
            synchronized (fails) {
                long[] f = fails.computeIfAbsent(who, k -> new long[] {0, now});
                f[0]++;
                allFails[0]++;
                if (fails.size() > 5000) fails.clear();
            }
            try {
                Thread.sleep(700);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            page(s, 401, loginPage("Wrong password."), null);
            return;
        }
        byte[] t = new byte[32];
        RANDOM.nextBytes(t);
        String token = hex(t);
        Iterator<Map.Entry<String, Long>> it = sessions.entrySet().iterator();
        while (it.hasNext()) if (it.next().getValue() < now) it.remove();
        if (sessions.size() > 20) sessions.clear();
        sessions.put(hex(sha(token)), now + SESSION_LIFE);
        redirect(s, "/admin", "kd_admin=" + token + "; Path=/admin; Max-Age=" + SESSION_LIFE / 1000
                + "; HttpOnly; Secure; SameSite=Strict");
    }

    private static String sessionOf(String head) {
        String c = WebSocket.header(head, "Cookie");
        if (c == null) return null;
        for (String part : c.split(";")) {
            part = part.trim();
            if (part.startsWith("kd_admin=")) return part.substring(9);
        }
        return null;
    }

    private boolean valid(String token) {
        if (token == null || token.length() != 64) return false;
        Long until = sessions.get(hex(sha(token)));
        return until != null && until > System.currentTimeMillis();
    }

    // ------------------------------------------------------------------ numbers

    synchronized String json() {
        sample();
        long now = System.currentTimeMillis();
        List<Live> rooms = live.get();
        rooms.sort((a, b) -> Integer.compare(b.people, a.people));
        int inRooms = 0;
        int active = 0;
        for (Live r : rooms) {
            inRooms += r.people;
            if (r.people > 1) active++;
        }
        StringBuilder j = new StringBuilder(4096);
        j.append("{\"now\":").append(now).append(",\"startedAt\":").append(startedAt);
        j.append(",\"live\":{\"online\":").append(online.getAsLong()).append(",\"rooms\":").append(rooms.size())
                .append(",\"active\":").append(active).append(",\"inRooms\":").append(inRooms)
                .append(",\"list\":[");
        for (int i = 0; i < Math.min(30, rooms.size()); i++) {
            Live r = rooms.get(i);
            if (i > 0) j.append(',');
            j.append("{\"people\":").append(r.people).append(",\"minutes\":").append((now - r.started) / 60_000L)
                    .append('}');
        }
        j.append("]},\"totals\":{\"meetings\":").append(roomsStarted.get()).append(",\"joins\":").append(joins.get())
                .append(",\"busy\":").append(busy.get()).append(",\"peak\":").append(peak).append(",\"peakAt\":")
                .append(peakAt).append(",\"bytes\":").append(bytesOut.getAsLong()).append('}');

        String month = LocalDate.now(ZONE).toString().substring(0, 7);
        long monthBytes = 0;
        for (Map.Entry<String, long[]> e : days.entrySet()) if (e.getKey().startsWith(month)) monthBytes += e.getValue()[3];
        j.append(",\"monthBytes\":").append(monthBytes);

        j.append(",\"days\":[");
        LocalDate d0 = LocalDate.now(ZONE).minusDays(13);
        long[] times = accountTimes.get();
        Map<String, Integer> signups = new HashMap<>();
        for (long t : times) {
            String k = Instant.ofEpochMilli(t).atZone(ZONE).toLocalDate().toString();
            signups.merge(k, 1, Integer::sum);
        }
        for (int i = 0; i < 14; i++) {
            String k = d0.plusDays(i).toString();
            long[] v = days.getOrDefault(k, new long[4]);
            if (i > 0) j.append(',');
            j.append("{\"d\":\"").append(k).append("\",\"meetings\":").append(v[0]).append(",\"joins\":").append(v[1])
                    .append(",\"peak\":").append(v[2]).append(",\"bytes\":").append(v[3]).append(",\"signups\":")
                    .append(signups.getOrDefault(k, 0)).append('}');
        }
        j.append("],\"hours\":[");
        long hour = now - now % 3600_000L;
        for (int i = 23; i >= 0; i--) {
            long h = hour - i * 3600_000L;
            long[] v = hours.getOrDefault(h, new long[2]);
            ZonedDateTime z = Instant.ofEpochMilli(h).atZone(ZONE);
            if (i < 23) j.append(',');
            j.append("{\"h\":").append(z.getHour()).append(",\"peak\":").append(v[0]).append(",\"bytes\":").append(v[1])
                    .append('}');
        }
        String today = LocalDate.now(ZONE).toString();
        j.append("],\"accounts\":{\"total\":").append(times.length).append(",\"today\":")
                .append(signups.getOrDefault(today, 0)).append('}');
        installsJson(j, now);
        siteJson(j);

        Runtime rt = Runtime.getRuntime();
        double cpu = -1;
        try {
            // Looked up by name: this file is also copied into the Android build, which has no such classes.
            Object os = Class.forName("java.lang.management.ManagementFactory")
                    .getMethod("getOperatingSystemMXBean").invoke(null);
            java.lang.reflect.Method m = Class.forName("com.sun.management.OperatingSystemMXBean")
                    .getMethod("getProcessCpuLoad");
            cpu = ((Number) m.invoke(os)).doubleValue();
        } catch (Throwable ignored) {
            // Not available here.
        }
        j.append(",\"server\":{\"memUsed\":").append(rt.totalMemory() - rt.freeMemory()).append(",\"memMax\":")
                .append(rt.maxMemory()).append(",\"threads\":").append(Thread.activeCount()).append(",\"cpu\":")
                .append(cpu < 0 ? "null" : String.format(java.util.Locale.ROOT, "%.3f", cpu))
                .append(",\"diskKept\":").append(file != null && file.exists()).append("}}");
        return j.toString();
    }

    // ------------------------------------------------------------------ http helpers

    private static void page(Socket s, int code, String html, String cookie) {
        send(s, code, "text/html; charset=utf-8", html, cookie);
    }

    private static void redirect(Socket s, String to, String cookie) {
        try {
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 303 See Other\r\nLocation: " + to + "\r\nContent-Length: 0\r\nCache-Control: no-store"
                    + (cookie == null ? "" : "\r\nSet-Cookie: " + cookie) + "\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
        } catch (IOException ignored) {
            // Ignore.
        } finally {
            closeQuietly(s);
        }
    }

    private static void send(Socket s, int code, String type, String body, String cookie) {
        try {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            String reason = code == 200 ? "OK" : code == 401 ? "Unauthorized" : code == 429 ? "Too Many Requests"
                    : code == 413 ? "Payload Too Large" : "Error";
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 " + code + " " + reason + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                    + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff"
                    + "\r\nX-Frame-Options: DENY\r\nX-Robots-Tag: noindex, nofollow"
                    + "\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline';"
                    + " img-src 'self' data:; connect-src 'self' https://api.github.com; form-action 'self';"
                    + " base-uri 'none'; frame-ancestors 'none'"
                    + (cookie == null ? "" : "\r\nSet-Cookie: " + cookie) + "\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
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
            // Ignore.
        }
    }

    static byte[] sha(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }

    // ------------------------------------------------------------------ pages

    private static final String STYLE = "<style>"
            + ":root{--v:#7E3BED;--t:#13C2B3;--ink:#14112E;--mut:#6B6886;--line:#E6E3F2;--paper:#F7F6FB}"
            + "*{box-sizing:border-box}body{margin:0;font-family:system-ui,-apple-system,'Segoe UI',Roboto,sans-serif;"
            + "background:var(--paper);color:var(--ink)}"
            + "</style>";

    private static final String OFF_PAGE = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"robots\" content=\"noindex\">"
            + "<title>Kindesk admin</title>" + STYLE + "</head><body style=\"padding:40px\"><h2>Admin panel is off</h2>"
            + "<p>Set <b>KINDESK_ADMIN_KEY</b> (12 or more characters) in Render → kindesk → Environment, then open this"
            + " page again.</p></body></html>";

    private static String loginPage(String error) {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"robots\" content=\"noindex\">"
                + "<title>Kindesk admin</title>" + STYLE + "<style>"
                + ".w{min-height:100vh;display:flex;align-items:center;justify-content:center;padding:20px;"
                + "background:linear-gradient(160deg,#7E3BED,#3D1691)}"
                + ".c{background:#fff;border-radius:22px;padding:34px 28px;width:100%;max-width:380px;box-shadow:0 20px 60px #0004}"
                + ".lg{width:52px;height:52px;border-radius:15px;background:var(--v);color:#fff;font-weight:800;font-size:26px;"
                + "display:flex;align-items:center;justify-content:center}"
                + "h1{font-size:22px;margin:18px 0 4px}p{color:var(--mut);margin:0 0 22px;font-size:14px}"
                + "input{width:100%;padding:14px;border:1.5px solid var(--line);border-radius:12px;font-size:16px}"
                + "input:focus{outline:none;border-color:var(--v)}"
                + "button{margin-top:14px;width:100%;padding:14px;border:0;border-radius:12px;background:var(--v);"
                + "color:#fff;font-size:16px;font-weight:700;cursor:pointer}.e{color:#D33;font-weight:600;margin-top:12px}"
                + "</style></head><body><div class=\"w\"><form class=\"c\" method=\"post\" action=\"/admin/login\">"
                + "<div class=\"lg\">K</div><h1>Kindesk owner panel</h1><p>Only for the owner. Enter your admin password.</p>"
                + "<input type=\"password\" name=\"key\" autocomplete=\"current-password\" placeholder=\"Admin password\" required autofocus>"
                + "<button type=\"submit\">Open dashboard</button>"
                + (error.isEmpty() ? "" : "<div class=\"e\">" + error + "</div>")
                + "</form></div></body></html>";
    }

    static final String DASHBOARD = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"robots\" content=\"noindex\">"
            + "<title>Kindesk · Owner dashboard</title>" + STYLE + "<style>"
            + "header{background:linear-gradient(135deg,#7E3BED,#4A1BA8);color:#fff;padding:22px 26px 74px}"
            + ".top{display:flex;align-items:center;gap:12px;max-width:1200px;margin:0 auto}"
            + ".lg{width:38px;height:38px;border-radius:11px;background:#fff;color:var(--v);font-weight:800;font-size:20px;"
            + "display:flex;align-items:center;justify-content:center}"
            + ".top h1{font-size:19px;margin:0}.top .s{opacity:.8;font-size:13px}.sp{flex:1}"
            + ".pill{background:#ffffff26;border-radius:99px;padding:6px 12px;font-size:13px;display:flex;align-items:center;gap:7px}"
            + ".dot{width:8px;height:8px;border-radius:50%;background:#4CF0C4;box-shadow:0 0 0 4px #4cf0c433}"
            + ".out{color:#fff;font-size:13px;text-decoration:none;border:1px solid #fff6;border-radius:99px;padding:6px 12px}"
            + "main{max-width:1200px;margin:-54px auto 40px;padding:0 18px}"
            + ".g{display:grid;gap:16px}.k4{grid-template-columns:repeat(4,1fr)}.k2{grid-template-columns:1.4fr 1fr}"
            + ".k3{grid-template-columns:repeat(3,1fr)}.g>*{min-width:0}"
            + "@media(max-width:900px){.k4{grid-template-columns:repeat(2,1fr)}.k2,.k3{grid-template-columns:1fr}}"
            + "@media(max-width:560px){header{padding:16px 16px 64px}.top{flex-wrap:wrap}.top h1{font-size:17px}"
            + ".sp{flex-basis:100%;height:0}main{padding:0 12px}.big{font-size:28px}.bar s,.bar b{font-size:8px}"
            + ".bars{gap:2px}td,th{padding:8px 3px;font-size:12px}}"
            + ".card{background:#fff;border-radius:18px;padding:18px 20px;border:1px solid var(--line);box-shadow:0 6px 24px #2a17600d}"
            + ".lab{font-size:12px;font-weight:700;letter-spacing:.06em;text-transform:uppercase;color:var(--mut)}"
            + ".big{font-size:34px;font-weight:800;margin:6px 0 2px;font-variant-numeric:tabular-nums}"
            + ".sm{font-size:13px;color:var(--mut)}.hi{border-top:4px solid var(--v)}.te{border-top:4px solid var(--t)}"
            + ".tabs{display:flex;gap:8px;margin:0 0 16px;flex-wrap:wrap}.tabs button,.chips button{border:0;border-radius:99px;padding:10px 18px;"
            + "font:600 14px inherit;background:#fff;color:#4A1BA8;box-shadow:0 2px 10px rgba(40,20,90,.12);cursor:pointer}"
            + ".tabs button.on{background:#14112E;color:#fff}.tabs span{opacity:.75;font-weight:500}"
            + ".chips{display:flex;gap:6px;flex-wrap:wrap;margin-top:12px}.chips button{padding:6px 14px;font-size:13px;box-shadow:none;background:#F1EEFB}"
            + ".chips button.on{background:#7E3BED;color:#fff}.tab>.g,.tab>.card{margin-top:16px}.tab>:first-child{margin-top:0}"
            + "h2{font-size:16px;margin:0 0 4px}.sec{margin-top:16px}"
            + ".bars{display:flex;align-items:flex-end;gap:5px;height:150px;margin-top:14px}"
            + ".bar{flex:1;min-width:0;display:flex;flex-direction:column;justify-content:flex-end;align-items:center;gap:4px;height:100%}"
            + ".bar i{display:block;width:100%;background:var(--v);border-radius:5px 5px 2px 2px;min-height:2px}"
            + ".bar.t i{background:var(--t)}.bar b{font-size:10px;color:var(--mut);font-weight:600}"
            + ".bar s{font-size:10px;color:var(--ink);text-decoration:none;font-weight:700;min-height:12px}"
            + "table{width:100%;border-collapse:collapse;font-size:14px;margin-top:10px}"
            + "td,th{padding:9px 6px;border-bottom:1px solid var(--line);text-align:left}th{font-size:12px;color:var(--mut)}"
            + "td.n,th.n{text-align:right;font-variant-numeric:tabular-nums}"
            + ".meter{height:10px;background:#EEEAF8;border-radius:99px;overflow:hidden;margin:10px 0 6px}"
            + ".meter i{display:block;height:100%;background:var(--v)}.meter.w i{background:#E8A317}.meter.r i{background:#D33}"
            + ".chip{display:inline-block;background:#F0EAFD;color:var(--v);border-radius:99px;padding:3px 10px;font-size:12px;"
            + "font-weight:700;margin:3px 4px 0 0}.empty{color:var(--mut);font-size:14px;padding:16px 0}"
            + ".note{font-size:12px;color:var(--mut);margin-top:22px;line-height:1.6}"
            + "</style></head><body>"
            + "<header><div class=\"top\"><div class=\"lg\">K</div><div><h1>Kindesk owner dashboard</h1>"
            + "<div class=\"s\" id=\"sub\">Loading…</div></div><div class=\"sp\"></div>"
            + "<div class=\"pill\"><span class=\"dot\"></span><span id=\"upd\">Live</span></div>"
            + "<a class=\"out\" href=\"/admin/logout\">Sign out</a></div></header><main>"
            + "<nav class=\"tabs\"><button data-t=\"users\" class=\"on\">👥 All users <span id=\"tcU\"></span></button><button data-t=\"overview\">📊 Overview</button><button data-t=\"money\">₹ Money <span id=\"tcM\"></span></button><button data-t=\"phones\">📱 Phones <span id=\"tcP\"></span></button></nav>"
            + "<section class=\"tab\" id=\"t-users\">"
            + "<div class=\"g k4\">"
            + "<div class=\"card hi\"><div class=\"lab\">Installed apps</div><div class=\"big\" id=\"uI\">–</div><div class=\"sm\" id=\"uI2\"></div></div>"
            + "<div class=\"card hi\"><div class=\"lab\">Downloads from website</div><div class=\"big\" id=\"dL\">–</div><div class=\"sm\" id=\"dL2\"></div></div>"
            + "<div class=\"card hi\"><div class=\"lab\">Registered (accounts)</div><div class=\"big\" id=\"uR\">–</div><div class=\"sm\" id=\"uR2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">Time used (all apps)</div><div class=\"big\" id=\"tu\">–</div><div class=\"sm\" id=\"tu2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">Most used tool</div><div class=\"big\" id=\"mu\" style=\"font-size:22px\">–</div><div class=\"sm\" id=\"mu2\"></div></div>"
            + "</div>"
            + "<div class=\"card sec\"><h2>Users</h2><div class=\"sm\">Each installed app, newest first. Tap a row to see its plan, time used and tools. Apps show as a short id, not a name; paying customers show their email.</div>"
            + "<div class=\"chips\" id=\"uf\"><button data-f=\"all\" class=\"on\">All</button><button data-f=\"reg\">Registered</button><button data-f=\"guest\">Guests</button><button data-f=\"paid\">Paid</button><button data-f=\"today\">Active today</button><button data-f=\"windows\">Windows</button></div>"
            + "<input id=\"uq\" placeholder=\"Search: id, email, plan, brand, version\" style=\"margin:12px 0 8px;width:100%;box-sizing:border-box;padding:10px;border:1px solid #E6E3F2;border-radius:10px\">"
            + "<div style=\"overflow-x:auto\"><table id=\"ut\"></table></div></div>"
            + "</section>"
            + "<section class=\"tab\" id=\"t-overview\" hidden>"
            + "<div class=\"g k4\">"
            + "<div class=\"card hi\"><div class=\"lab\">Online now</div><div class=\"big\" id=\"on\">–</div><div class=\"sm\" id=\"on2\"></div></div>"
            + "<div class=\"card hi\"><div class=\"lab\">Live meetings / help</div><div class=\"big\" id=\"rm\">–</div><div class=\"sm\" id=\"rm2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">Downloads (all time)</div><div class=\"big\" id=\"dl\">–</div><div class=\"sm\" id=\"dl2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">Website (kindesk.onrender.com)</div><div class=\"big\" id=\"sv\">–</div><div class=\"sm\" id=\"sv2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">Accounts</div><div class=\"big\" id=\"ac\">–</div><div class=\"sm\" id=\"ac2\"></div></div>"
            + "</div>"
            + "<div class=\"g k4 sec\">"
            + "<div class=\"card hi\"><div class=\"lab\">Installed apps (all time)</div><div class=\"big\" id=\"in\">–</div><div class=\"sm\" id=\"in2\"></div></div>"
            + "<div class=\"card hi\"><div class=\"lab\">New installs today</div><div class=\"big\" id=\"nw\">–</div><div class=\"sm\" id=\"nw2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">Opened the app today</div><div class=\"big\" id=\"da\">–</div><div class=\"sm\" id=\"da2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">Active this month</div><div class=\"big\" id=\"ma\">–</div><div class=\"sm\" id=\"ma2\"></div></div>"
            + "</div>"
            + "<div class=\"g k2 sec\">"
            + "<div class=\"card\"><h2>New installs, last 14 days</h2><div class=\"sm\">Apps opened for the first time each day</div>"
            + "<div class=\"bars\" id=\"idays\"></div></div>"
            + "<div class=\"card\"><h2>Daily active apps, last 14 days</h2><div class=\"sm\">Different apps opened each day</div>"
            + "<div class=\"bars\" id=\"adays\"></div></div></div>"
            + "<div class=\"g k4 sec\">"
            + "<div class=\"card\"><h2>App versions</h2><table id=\"tv\"></table></div>"
            + "<div class=\"card\"><h2>Phone brands</h2><table id=\"tb\"></table></div>"
            + "<div class=\"card\"><h2>Android / Windows version</h2><table id=\"to\"></table></div>"
            + "<div class=\"card\"><h2>App language</h2><table id=\"tl\"></table></div></div>"
            + "<div class=\"g k4 sec\">"
            + "<div class=\"card hi\"><div class=\"lab\">On Free</div><div class=\"big\" id=\"pf\">–</div><div class=\"sm\" id=\"pf2\"></div></div>"
            + "<div class=\"card hi\"><div class=\"lab\">Paying accounts</div><div class=\"big\" id=\"pp\">–</div><div class=\"sm\" id=\"pp2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">Signed in (active apps)</div><div class=\"big\" id=\"ps\">–</div><div class=\"sm\" id=\"ps2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">AI credits used this month</div><div class=\"big\" id=\"pa\">–</div><div class=\"sm\" id=\"pa2\"></div></div>"
            + "</div>"
            + "<div class=\"g k2 sec\">"
            + "<div class=\"card\"><h2>Active apps by plan</h2><div class=\"sm\">Apps opened in the last 30 days</div><table id=\"tp\"></table></div>"
            + "<div class=\"card\"><h2>Paid customers you added</h2><div class=\"sm\">From Record a payment below. Only you see this list.</div><table id=\"tg\"></table></div></div>"
            + "<div class=\"g k2 sec\">"
            + "<div class=\"card\"><h2>Last 14 days</h2><div class=\"sm\">Meetings and help sessions started each day</div>"
            + "<div class=\"bars\" id=\"days\"></div></div>"
            + "<div class=\"card\"><h2>Last 24 hours</h2><div class=\"sm\">Most people online in each hour (IST)</div>"
            + "<div class=\"bars\" id=\"hours\"></div></div></div>"
            + "<div class=\"g k3 sec\">"
            + "<div class=\"card\"><h2>Since the server started</h2><table id=\"tot\"></table></div>"
            + "<div class=\"card\"><h2>Free server limits</h2><div class=\"sm\">Render free plan: 5 GB data a month</div>"
            + "<div class=\"meter\" id=\"mm\"><i style=\"width:0\"></i></div><div class=\"sm\" id=\"mt\"></div>"
            + "<div class=\"sm\" style=\"margin-top:14px\">Memory</div><div class=\"meter\" id=\"mem\"><i style=\"width:0\"></i></div>"
            + "<div class=\"sm\" id=\"memt\"></div><div class=\"sm\" style=\"margin-top:14px\" id=\"cpu\"></div></div>"
            + "<div class=\"card\"><h2>Downloads by file</h2><table id=\"files\"></table><div id=\"vers\" style=\"margin-top:10px\"></div></div>"
            + "</div>"
            + "<div class=\"g k2 sec\">"
            + "<div class=\"card\"><h2>Meetings running right now</h2><div class=\"sm\">Only sizes and times. Codes, names and"
            + " content are never shown here: they are locked end to end.</div><table id=\"live\"></table></div>"
            + "<div class=\"card\"><h2>Day by day</h2><table id=\"daytab\"></table></div></div>"
            + "</section>"
            + "<section class=\"tab\" id=\"t-phones\" hidden>"
            + "<div class=\"card sec\"><h2>Remote help by phone brand</h2><div class=\"sm\">How control goes on each brand: how often help was asked, how often a tap really reached the phone, and the most common reason it stopped. Fix the worst brand first. Counts only, from apps with Help improve Kindesk on (1.0.60 or newer).</div>"
            + "<div style=\"overflow-x:auto;margin-top:10px\"><table id=\"pb\"></table></div></div>"
            + "<div class=\"card sec\"><h2>By model and Android version</h2><div style=\"overflow-x:auto;margin-top:10px\"><table id=\"pm\"></table></div></div>"
            + "<div class=\"card sec\"><h2>What the problems mean</h2><div class=\"sm\"><b>Switch off</b>: remote help was never switched on. <b>Stopped by phone</b>: on, but the brand's battery saver killed it (Oppo, Vivo, Xiaomi). <b>Stopped mid-help</b>: killed while being helped. <b>Screen share cancelled</b>: they didn't tap Start now. <b>Refused</b>: they said no. <b>Phone call</b>: blocked for safety during a call. <b>Private screen</b>: banking / UPI / password screen. <b>Tap fallback</b>: Android ignored a gesture and Kindesk pressed the button directly. <b>Battery limited</b>: stopped while battery was still restricted.</div></div>"
            + "</section>"
            + "<section class=\"tab\" id=\"t-money\" hidden>"
            + "<div class=\"g k2\">"
            + "<div class=\"card hi\"><div class=\"lab\">Money this month</div><div class=\"big\" id=\"mo\">–</div><div class=\"sm\" id=\"mo2\"></div></div>"
            + "<div class=\"card te\"><div class=\"lab\">Money all time</div><div class=\"big\" id=\"mall\">–</div><div class=\"sm\" id=\"mall2\"></div></div>"
            + "</div>"
            + "<div class=\"card sec\"><h2>Transactions</h2><div class=\"sm\">Every payment and plan you recorded. Online payments (Razorpay / Play) will appear here once payments are switched on.</div>"
            + "<div style=\"overflow-x:auto;margin-top:10px\"><table id=\"tx\"></table></div></div>"
            + "<div class=\"card sec\"><h2>Record a payment or give a plan</h2><div class=\"sm\">For a customer who paid you directly (school, "
            + "office, family) or a free gift (amount 0). They must have a Kindesk account with this email. It is saved in Transactions.</div>"
            + "<div style=\"display:flex;flex-wrap:wrap;gap:8px;margin-top:12px\">"
            + "<input id=\"gEmail\" type=\"email\" placeholder=\"Email of their Kindesk account\" style=\"flex:2;min-width:200px;padding:10px;border:1px solid #E6E3F2;border-radius:10px\">"
            + "<select id=\"gPlan\" style=\"flex:1;min-width:120px;padding:10px;border:1px solid #E6E3F2;border-radius:10px\">"
            + "<option value=\"care\">Kindesk Care</option><option value=\"pro\">Kindesk Pro</option>"
            + "<option value=\"institution\">Institution</option><option value=\"free\">Remove plan</option></select>"
            + "<input id=\"gDays\" type=\"number\" value=\"30\" min=\"1\" style=\"width:90px;padding:10px;border:1px solid #E6E3F2;border-radius:10px\">"
            + "<input id=\"gAmt\" type=\"number\" min=\"0\" placeholder=\"Amount ₹\" style=\"width:110px;padding:10px;border:1px solid #E6E3F2;border-radius:10px\">"
            + "<select id=\"gMet\" style=\"width:120px;padding:10px;border:1px solid #E6E3F2;border-radius:10px\"><option>UPI</option><option>Bank transfer</option><option>Cash</option><option>Cheque</option><option>Razorpay</option><option>Gift</option></select>"
            + "<input id=\"gNote\" placeholder=\"Note (e.g. UPI ref, school name)\" style=\"flex:2;min-width:180px;padding:10px;border:1px solid #E6E3F2;border-radius:10px\">"
            + "<button id=\"gGo\" style=\"padding:10px 18px;border:0;border-radius:10px;background:#7E3BED;color:#fff;font-weight:700\">Save</button>"
            + "</div><div class=\"sm\" id=\"gMsg\" style=\"margin-top:8px\"></div></div>"
            + "</section>"
            + "<div id=\"um\" style=\"display:none;position:fixed;inset:0;background:rgba(20,17,46,.55);z-index:50;align-items:center;justify-content:center;padding:16px\">"
            + "<div class=\"card\" style=\"max-width:640px;width:100%;max-height:88vh;overflow:auto;position:relative\">"
            + "<button id=\"umx\" style=\"position:absolute;top:12px;right:12px;border:0;background:#F1EEFB;border-radius:99px;width:32px;height:32px;font-size:16px\">✕</button>"
            + "<div id=\"umb\"></div></div></div>"
            + "<div class=\"note\" id=\"note\"></div>"
            + "</main><script>"
            + "const $=id=>document.getElementById(id);"
            + "const fmt=n=>n==null?'–':Number(n).toLocaleString('en-IN');"
            + "const mb=b=>b>=1073741824?(b/1073741824).toFixed(2)+' GB':b>=1048576?(b/1048576).toFixed(1)+' MB':Math.round(b/1024)+' KB';"
            + "const esc=s=>String(s).replace(/[&<>\"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','\"':'&quot;'}[c]));"
            + "function ago(ms){const s=Math.floor(ms/1000);if(s<3600)return Math.floor(s/60)+' min';"
            + "if(s<86400)return Math.floor(s/3600)+' h '+Math.floor(s%3600/60)+' min';return Math.floor(s/86400)+' days'}"
            + "function bars(el,items,val,lab,cls){const m=Math.max(1,...items.map(val));"
            + "el.innerHTML=items.map(x=>'<div class=\"bar '+(cls||'')+'\"><s>'+(val(x)||'')+'</s><i style=\"height:'"
            + "+(val(x)/m*100)+'%\"></i><b>'+lab(x)+'</b></div>').join('')}"
            + "async function load(){let r;try{r=await fetch('/admin/data',{cache:'no-store'})}catch(e){$('upd').textContent='Offline';return}"
            + "if(r.status==401){location.href='/admin';return}const d=await r.json();"
            + "$('sub').textContent='Server up for '+ago(d.now-d.startedAt)+' · kindesk.onrender.com · dashboard v60';"
            + "$('upd').textContent='Live · '+new Date(d.now).toLocaleTimeString('en-IN',{hour:'2-digit',minute:'2-digit',second:'2-digit'});"
            + "$('on').textContent=fmt(d.live.online);$('on2').textContent='Peak '+fmt(d.totals.peak)+(d.totals.peakAt?' · '+new Date(d.totals.peakAt).toLocaleString('en-IN',{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'}):'');"
            + "$('rm').textContent=fmt(d.live.active);$('rm2').textContent=fmt(d.live.inRooms)+' people inside · '+fmt(d.live.rooms-d.live.active)+' waiting for someone';"
            + "$('ac').textContent=fmt(d.accounts.total);$('ac2').textContent='+'+fmt(d.accounts.today)+' signed up today';"
            + "const I=d.installs;$('in').textContent=fmt(I.total);$('in2').textContent=fmt(I.android)+' Android · '+fmt(I.windows)+' Windows · '+fmt(I.mac||0)+' Mac · '+fmt(I.web||0)+' browser';"
            + "const S=d.site;if(S){const t=k=>(S[k]||[0,0])[0];$('sv').textContent=fmt(t('visit.download'));$('sv2').textContent='Download page visits · '+fmt(t('visit.web'))+' browser meeting opens · '+fmt(t('dl.android')+t('dl.windows')+t('dl.windows-zip')+t('dl.mac-arm')+t('dl.mac-intel'))+' download clicks';}"
            + "$('nw').textContent=fmt(I.newToday);$('nw2').textContent=fmt(I.new7)+' in the last 7 days';"
            + "$('da').textContent=fmt(I.dau);$('da2').textContent=fmt(I.wau)+' in the last 7 days';"
            + "$('ma').textContent=fmt(I.mau);$('ma2').textContent=fmt(I.quiet30)+' not opened for 30+ days';"
            + "bars($('idays'),I.days,x=>x.new,x=>x.d.slice(8));bars($('adays'),I.days,x=>x.active,x=>x.d.slice(8),'t');"
            + "const tab=(id,l)=>$(id).innerHTML=l.length?l.map(r=>'<tr><td>'+esc(r[0])+'</td><td class=n><b>'+fmt(r[1])+'</b></td></tr>').join(''):'<div class=empty>No data yet.</div>';"
            + "tab('tv',I.versions);tab('tb',I.brands);tab('to',I.os);tab('tl',I.langs.map(r=>[({mr:'Marathi',hi:'Hindi',en:'English'})[r[0]]||r[0],r[1]]));"
            + "const P=d.pro||{},pn={free:'Free',care:'Kindesk Care',pro:'Kindesk Pro',institution:'Institution'};"
            + "const paid=(P.care||0)+(P.pro||0)+(P.institution||0);const fr=(I.plans.find(r=>r[0]=='free')||[0,0])[1];"
            + "$('pf').textContent=fmt(fr);$('pf2').textContent=P.launch?'Launch offer: everyone gets Premium free until '+P.freeUntil:'Free plan after the launch offer';"
            + "$('pp').textContent=fmt(paid);$('pp2').textContent=fmt(P.care)+' Care · '+fmt(P.pro)+' Pro · '+fmt(P.institution)+' Institution'+(P.expired?' · '+fmt(P.expired)+' ran out':'');"
            + "$('ps').textContent=fmt(I.signedIn);$('ps2').textContent=fmt(I.mau-I.signedIn)+' use it without an account';"
            + "$('pa').textContent=fmt(P.aiCredits);$('pa2').textContent=P.aiOn?fmt(P.aiUsers)+' apps or accounts used AI':'AI is off (no Sarvam key)';"
            + "tab('tp',I.plans.map(r=>[pn[r[0]]||r[0],r[1]]));money(d);"
            + "$('tg').innerHTML=d.grants.length?'<tr><th>Email</th><th>Plan</th><th class=n>Until</th></tr>'+d.grants.map(g=>'<tr><td>'+esc(g.email)+'</td><td>'+esc(pn[g.plan]||g.plan)"
            + "+'</td><td class=n'+(g.active?'':' style=\"color:#e5484d\"')+'>'+new Date(g.until).toLocaleDateString('en-IN',{day:'numeric',month:'short',year:'numeric'})+(g.active?'':' (ended)')+'</td></tr>').join(''):'<div class=empty>No paid customers added yet.</div>';"
            + "bars($('days'),d.days,x=>x.meetings,x=>x.d.slice(8));"
            + "bars($('hours'),d.hours,x=>x.peak,x=>x.h,'t');"
            + "$('tot').innerHTML=[['Meetings and help sessions',d.totals.meetings],['People who joined',d.totals.joins],"
            + "['Most people online at once',d.totals.peak],['Turned away (server full)',d.totals.busy],['Data sent',mb(d.totals.bytes)]]"
            + ".map(r=>'<tr><td>'+r[0]+'</td><td class=n><b>'+(typeof r[1]=='number'?fmt(r[1]):r[1])+'</b></td></tr>').join('');"
            + "const lim=5*1073741824,p=Math.min(100,d.monthBytes/lim*100);$('mm').className='meter'+(p>90?' r':p>70?' w':'');"
            + "$('mm').firstChild.style.width=p+'%';$('mt').textContent=mb(d.monthBytes)+' used this month ('+p.toFixed(1)+'%)';"
            + "const mp=d.server.memUsed/d.server.memMax*100;$('mem').className='meter'+(mp>90?' r':mp>75?' w':'');"
            + "$('mem').firstChild.style.width=mp+'%';$('memt').textContent=mb(d.server.memUsed)+' of '+mb(d.server.memMax);"
            + "$('cpu').textContent=d.server.cpu==null?'':'Server CPU now: '+(d.server.cpu*100).toFixed(1)+'% · '+d.server.threads+' threads';"
            + "$('live').innerHTML=d.live.list.length?'<tr><th>#</th><th class=n>People</th><th class=n>Running for</th></tr>'"
            + "+d.live.list.map((x,i)=>'<tr><td>'+(i+1)+'</td><td class=n><b>'+x.people+'</b></td><td class=n>'+x.minutes+' min</td></tr>').join('')"
            + ":'<div class=empty>No meetings right now.</div>';"
            + "$('daytab').innerHTML='<tr><th>Day</th><th class=n>Meetings</th><th class=n>Joins</th><th class=n>Peak</th><th class=n>Sign-ups</th><th class=n>Data</th></tr>'"
            + "+d.days.slice().reverse().slice(0,7).map(x=>'<tr><td>'+new Date(x.d+'T00:00').toLocaleDateString('en-IN',{day:'numeric',month:'short'})"
            + "+'</td><td class=n>'+fmt(x.meetings)+'</td><td class=n>'+fmt(x.joins)+'</td><td class=n>'+fmt(x.peak)+'</td><td class=n>'+fmt(x.signups)"
            + "+'</td><td class=n>'+mb(x.bytes)+'</td></tr>').join('');"
            + "$('note').innerHTML='Counts only: Kindesk never stores who met whom, room codes, screens, voices or messages. Installs are counted by a random app id, never by name, number or email.'"
            + "+(d.server.diskKept?'':' On the free server, history and accounts start again from zero whenever the server restarts or sleeps; a Render disk keeps them.')}"
            + "async function gh(){try{const r=await fetch('https://api.github.com/repos/BODARE/KINDESK/releases?per_page=100');"
            + "if(!r.ok)throw 0;const rs=await r.json();const by={};let tot=0;"
            + "rs.forEach(rel=>rel.assets.forEach(a=>{by[a.name]=(by[a.name]||0)+a.download_count;tot+=a.download_count}));"
            + "$('dl').textContent=fmt(tot);const names={'Kindesk.apk':'Android app','Kindesk-Setup.exe':'Windows installer',"
            + "'Kindesk-Windows.zip':'Windows zip','Kindesk-PlayStore.aab':'Play Store file'};"
            + "$('dl2').textContent=fmt(by['Kindesk.apk']||0)+' Android · '+fmt((by['Kindesk-Setup.exe']||0)+(by['Kindesk-Windows.zip']||0))+' Windows · '+fmt((by['Kindesk-Mac-AppleSilicon.dmg']||0)+(by['Kindesk-Mac-Intel.dmg']||0))+' Mac';"
            + "$('files').innerHTML=Object.keys(by).sort((a,b)=>by[b]-by[a]).map(n=>'<tr><td>'+esc(names[n]||n)+'</td><td class=n><b>'+fmt(by[n])+'</b></td></tr>').join('');"
            + "$('vers').innerHTML='<div class=sm>Latest versions</div>'+rs.slice(0,5).map(rel=>{const c=rel.assets.reduce((s,a)=>s+a.download_count,0);"
            + "return '<span class=chip>'+esc(rel.tag_name)+' · '+fmt(c)+'</span>'}).join('')}"
            + "catch(e){$('dl').textContent='–';$('dl2').textContent='GitHub not reachable right now'}}"
            + "document.getElementById('gGo').onclick=async()=>{const b=new URLSearchParams({email:$('gEmail').value,"
            + "plan:$('gPlan').value,days:$('gDays').value,amount:$('gAmt').value||'0',method:$('gMet').value,note:$('gNote').value});try{const r=await fetch('/admin/grant',{method:'POST',body:b});"
            + "const j=await r.json();$('gMsg').textContent=j.message||j.error||'';load();users();}catch(e){$('gMsg').textContent='Failed';}};"
            + "const FN={'f.c_ask':'Help asked on this phone','f.c_worked':'Help worked','f.c_setup':'Help: switch was off','f.c_stopped':'Help: stopped by phone','f.c_stopped_mid':'Help: stopped mid-help','f.c_noshare':'Help: share cancelled','f.c_refused':'Help refused','f.c_call':'Help: during a call','f.c_private':'Help: private screen','f.c_tapfix':'Tap fallbacks','f.c_gcancel':'Gestures cancelled','f.c_stop_battery':'Help: battery limited','m.meeting':'Meetings (min)','m.help':'Remote help (min)','m.fleet':'Fleet (min)','f.meeting_hosted':'Meetings hosted',"
            + "'f.fleet_started':'Fleets started','f.gave_help':'Gave help','f.got_help':'Got help','f.share_screen':'Shared screen','f.chat':'Chat messages',"
            + "'f.draw':'Draw on screen','f.file_sent':'Files sent','f.quiz':'Class quizzes','f.teach_mode':'Teach mode','f.ai_minutes':'AI minutes',"
            + "'f.translate':'Live translation','f.ai_ask':'Ask AI','f.doc_reader':'Document reader','f.tasks':'Task tracker','f.meeting_pack':'Meeting pack',"
            + "'f.guide_saved':'Guides saved','f.phone_doctor':'Phone Doctor','f.recipe_run':'Recipes run'};"
            + "const PN={free:'Free',care:'Kindesk Care',pro:'Kindesk Pro',institution:'Institution'};"
            + "const hm=m=>m>=60?Math.floor(m/60)+' h '+(m%60)+' min':m+' min';"
            + "const dt=t=>new Date(t).toLocaleString('en-IN',{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'});"
            + "let U=[],UF='all';const T0=new Date();T0.setHours(0,0,0,0);"
            + "const pass=u=>UF=='all'||(UF=='reg'&&u.signed)||(UF=='guest'&&!u.signed)||(UF=='paid'&&u.plan!='free')||(UF=='today'&&u.last>=T0.getTime())||(UF=='windows'&&u.platform=='windows');"
            + "function showTab(t){if(!$('t-'+t))t='users';document.querySelectorAll('.tab').forEach(x=>x.hidden=x.id!='t-'+t);"
            + "document.querySelectorAll('.tabs button').forEach(b=>b.classList.toggle('on',b.dataset.t==t));if(location.hash!='#'+t)history.replaceState(null,'','#'+t)}"
            + "document.querySelectorAll('.tabs button').forEach(b=>b.onclick=()=>showTab(b.dataset.t));showTab((location.hash||'#users').slice(1));"
            + "document.querySelectorAll('#uf button').forEach(b=>b.onclick=()=>{UF=b.dataset.f;document.querySelectorAll('#uf button').forEach(x=>x.classList.toggle('on',x==b));drawUsers()});"
            + "function drawUsers(){const q=($('uq').value||'').toLowerCase();"
            + "const l=U.filter(u=>pass(u)&&(!q||[u.id,u.email||'',u.plan,PN[u.plan]||'',u.brand,u.version,u.platform].join(' ').toLowerCase().includes(q)));"
            + "$('ut').innerHTML=l.length?'<tr><th>User</th><th>Account</th><th>Plan</th><th>Phone</th><th>Version</th><th class=n>Time used</th><th class=n>Opens</th><th class=n>Installed</th><th class=n>Last seen</th></tr>'"
            + "+l.map((u,i)=>'<tr style=\"cursor:pointer\" data-i=\"'+U.indexOf(u)+'\"><td><b>'+esc(u.email||('App '+u.id))+'</b></td><td>'+(u.signed?'<span class=chip>Registered</span>':'<span class=sm>Guest</span>')+'</td><td>'"
            + "+(u.plan=='free'?'Free':'<span class=chip>'+esc(PN[u.plan]||u.plan)+'</span>')+'</td><td>'+esc(u.platform=='windows'?'Windows PC':(u.brand||'Android'))+'</td><td>'+esc(u.version||'–')+'</td><td class=n>'"
            + "+hm(u.minutes)+'</td><td class=n>'+fmt(u.opens)+'</td><td class=n>'+dt(u.first)+'</td><td class=n>'+dt(u.last)+'</td></tr>').join('')"
            + ":'<div class=empty>'+(U.length?'No match.':'No users yet. Every phone or PC with Kindesk 1.0.54 or newer appears here as soon as the app is opened.')+'</div>';"
            + "$('ut').querySelectorAll('tr[data-i]').forEach(r=>r.onclick=()=>showUser(U[+r.dataset.i]))}"
            + "function showUser(u){const c=Object.keys(u.counts).filter(k=>k.startsWith('f.')).sort((a,b)=>u.counts[b]-u.counts[a]);"
            + "const mx=Math.max(1,...u.days);"
            + "$('umb').innerHTML='<h2 style=\"margin-top:0\">'+esc(u.email||('App '+u.id))+'</h2><div class=sm>'+(u.signed?'Signed in':'Uses Kindesk without an account')+' · '+esc(u.platform=='windows'?'Windows':'Android')+'</div>'"
            + "+'<table style=\"margin-top:12px\"><tr><td>Plan</td><td class=n><b>'+esc(PN[u.plan]||u.plan)+'</b></td></tr><tr><td>Phone / PC</td><td class=n>'+esc((u.brand||'')+' · '+(u.platform=='windows'?'':'Android ')+(u.os||''))+'</td></tr>'"
            + "+'<tr><td>App version</td><td class=n>'+esc(u.version||'–')+'</td></tr><tr><td>Language</td><td class=n>'+esc(({mr:'Marathi',hi:'Hindi',en:'English'})[u.lang]||u.lang||'–')+'</td></tr>'"
            + "+'<tr><td>First opened</td><td class=n>'+dt(u.first)+'</td></tr><tr><td>Last opened</td><td class=n>'+dt(u.last)+'</td></tr>'"
            + "+'<tr><td>Times opened</td><td class=n>'+fmt(u.opens)+'</td></tr><tr><td><b>Total time used</b></td><td class=n><b>'+hm(u.minutes)+'</b></td></tr>'"
            + "+['m.meeting','m.help','m.fleet'].map(k=>'<tr><td>&nbsp;&nbsp;'+FN[k].replace(' (min)','')+'</td><td class=n>'+hm(u.counts[k]||0)+'</td></tr>').join('')+'</table>'"
            + "+'<h2 style=\"margin-top:18px\">Time per day, last 14 days</h2><div class=\"bars\" style=\"height:120px\">'+u.days.map((m,i)=>'<div class=\"bar\"><s>'+(m||'')+'</s><i style=\"height:'+(m/mx*100)+'%\"></i><b>'+(14-i==1?'today':'')+'</b></div>').join('')+'</div>'"
            + "+'<h2 style=\"margin-top:18px\">Tools used</h2>'+(c.length?'<table>'+c.map(k=>'<tr><td>'+esc(FN[k]||k)+'</td><td class=n><b>'+fmt(u.counts[k])+'</b></td></tr>').join('')+'</table>':'<div class=empty>No tools used yet.</div>')"
            + "+'<div class=sm style=\"margin-top:12px\">Only numbers. Kindesk never stores who they met, codes, screens, voices or messages.</div>';$('um').style.display='flex'}"
            + "$('umx').onclick=()=>$('um').style.display='none';$('um').onclick=e=>{if(e.target.id=='um')$('um').style.display='none'};$('uq').oninput=drawUsers;"
            + "const PK={c_setup:'Switch off',c_stopped:'Stopped by phone',c_stopped_mid:'Stopped mid-help',c_noshare:'Screen share cancelled',c_refused:'Refused',c_call:'Phone call',c_private:'Private screen'};"
            + "function prow(r,K,first){const v={};K.forEach((k,i)=>v[k]=r.n[i]);const pc=v.c_ask?Math.min(100,Math.round(100*v.c_worked/v.c_ask)):0;"
            + "const pr=Object.keys(PK).filter(k=>v[k]>0).sort((a,b)=>v[b]-v[a]);const col=pc>=80?'#0E8F84':pc>=50?'#B7791F':'#C53030';"
            + "return '<tr><td><b>'+esc(first?r.name.charAt(0).toUpperCase()+r.name.slice(1):r.name)+'</b></td><td class=n>'+fmt(v.phones)+'</td><td class=n>'+fmt(v.c_ask)+'</td><td class=n>'+fmt(v.c_worked)"
            + "+'</td><td class=n><b style=\"color:'+col+'\">'+pc+'%</b></td><td>'+(pr.length?PK[pr[0]]+' ('+fmt(v[pr[0]])+')':'–')+'</td><td class=n>'+fmt(v.c_tapfix)+'</td><td class=n>'+fmt(v.c_stop_battery)+'</td></tr>'}"
            + "async function phones(){try{const r=await fetch('/admin/phones',{cache:'no-store'});if(!r.ok)return;const P=await r.json();"
            + "const H='<tr><th>Phone</th><th class=n>Phones</th><th class=n>Help asked</th><th class=n>Worked</th><th class=n>Success</th><th>Main problem</th><th class=n>Tap fallbacks</th><th class=n>Battery limited</th></tr>';"
            + "$('tcP').textContent=P.brands.length?'('+P.brands.length+')':'';"
            + "$('pb').innerHTML=P.brands.length?H+P.brands.map(b=>prow(b,P.keys,true)).join(''):'<div class=empty>No help requests yet. As soon as phones with 1.0.60 get help, each brand shows here.</div>';"
            + "$('pm').innerHTML=P.models.length?H.replace('Phone<','Model<')+P.models.map(b=>prow(b,P.keys,false)).join(''):'<div class=empty>Nothing yet.</div>'}catch(e){}}"
            + "async function users(){try{const r=await fetch('/admin/users',{cache:'no-store'});if(!r.ok)return;U=await r.json();"
            + "let tot=0;const sum={};U.forEach(u=>{tot+=u.minutes;Object.keys(u.counts).forEach(k=>{if(k.startsWith('f.'))sum[k]=(sum[k]||0)+u.counts[k]})});"
            + "const sg=U.filter(u=>u.signed).length;$('uR2').textContent=fmt(sg)+' registered · '+fmt(U.length-sg)+' guests in the list below';$('tcU').textContent='('+fmt(U.length)+')';"
            + "$('tu').textContent=hm(tot);$('tu2').textContent='across '+fmt(U.length)+' apps';const top=Object.keys(sum).sort((a,b)=>sum[b]-sum[a]);"
            + "$('mu').textContent=top.length?(FN[top[0]]||top[0]):'–';$('mu2').textContent=top.slice(0,3).map(k=>(FN[k]||k)+' '+fmt(sum[k])).join(' · ');drawUsers()}catch(e){}}"
            + "function money(d){const I=d.installs;if(I){$('uI').textContent=fmt(I.total);$('uI2').textContent=fmt(I.android)+' Android · '+fmt(I.windows)+' Windows · '+fmt(I.mac||0)+' Mac · '+fmt(I.web||0)+' browser · '+fmt(I.newToday)+' new today'}"
            + "const S=d.site;if(S){const t=k=>(S[k]||[0,0])[0],n=k=>(S[k]||[0,0])[1];$('dL').textContent=fmt(t('dl.android')+t('dl.windows')+t('dl.windows-zip')+t('dl.mac-arm')+t('dl.mac-intel'));"
            + "$('dL2').textContent=fmt(t('dl.android'))+' Android · '+fmt(t('dl.windows')+t('dl.windows-zip'))+' Windows · '+fmt(t('dl.mac-arm')+t('dl.mac-intel'))+' Mac · today '+fmt(n('dl.android')+n('dl.windows')+n('dl.windows-zip')+n('dl.mac-arm')+n('dl.mac-intel'))+' · site visits '+fmt(t('visit.download'))+' · browser opens '+fmt(t('visit.web'))}"
            + "if(d.accounts)$('uR').textContent=fmt(d.accounts.total);"
            + "const M=d.money;if(!M)return;const r=n=>'₹'+fmt(n);$('tcM').textContent=M.month?'('+r(M.month)+')':'';$('mo').textContent=r(M.month);$('mo2').textContent=fmt(M.monthCount)+' payments this month';"
            + "$('mall').textContent=r(M.all);$('mall2').textContent=fmt(M.count)+' records';"
            + "$('tx').innerHTML=M.list.length?'<tr><th>Date</th><th>Customer</th><th>Plan</th><th class=n>Days</th><th class=n>Amount</th><th>Method</th><th>Note</th></tr>'"
            + "+M.list.map(p=>'<tr><td>'+dt(p.at)+'</td><td>'+esc(p.email)+'</td><td>'+esc(PN[p.plan]||(p.plan=='free'?'Removed':p.plan))+'</td><td class=n>'+fmt(p.days)"
            + "+'</td><td class=n><b>'+(p.amount?r(p.amount):'–')+'</b></td><td>'+esc(p.method)+'</td><td>'+esc(p.note)+'</td></tr>').join(''):'<div class=empty>No transactions yet. Record one below.</div>'}"
            + "load();gh();users();phones();setInterval(load,10000);setInterval(users,30000);setInterval(phones,60000);setInterval(gh,300000);"
            + "</script></body></html>";
}
