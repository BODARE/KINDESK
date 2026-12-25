package app.kindesk;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Plans and AI on the server. The server, not the app, decides who has which plan and how much AI they may use,
 * so nobody can unlock Premium by changing the app.
 *
 * Plans: free, care (families), pro (offices, teachers), institution. Until KINDESK_FREE_UNTIL (launch offer)
 * everyone gets Premium features, with a monthly AI allowance that protects the AI bill.
 *
 * AI (Kindesk Secretary): minutes and answers from a meeting's transcript, and caption translation, through
 * Sarvam AI (Indian languages). Off unless KINDESK_AI_KEY is set. Only text the user's own app sends is used;
 * nothing is kept after the answer except a usage count.
 */
final class KindeskPro {

    /** The AI service address (a test server can be set with KINDESK_AI_BASE). */
    static final String AI_BASE = System.getenv("KINDESK_AI_BASE") != null ? System.getenv("KINDESK_AI_BASE")
            : "https://api.sarvam.ai";
    static final int MAX_TEXT = 20_000;

    /** AI credits each action costs, and each plan's monthly allowance. */
    static final int COST_MINUTES = 10;
    static final int COST_ASK = 3;
    static final int COST_TRANSLATE = 1;
    static final int COST_DOC = 8;

    static int allowance(String plan, boolean launch) {
        switch (plan) {
            case "institution":
                return 3000;
            case "pro":
                return 400;
            case "care":
                return 120;
            default:
                return launch ? 100 : 20;
        }
    }

    private final String aiKey;
    private final LocalDate freeUntil;
    private final File plansFile;
    private final File usageFile;
    private final Properties plans = new Properties();
    private final Properties usage = new Properties();
    private final Map<String, long[]> rate = new HashMap<>();

    KindeskPro(String aiKey, String freeUntil, File folder) {
        this.aiKey = aiKey == null || aiKey.trim().isEmpty() ? null : aiKey.trim();
        LocalDate fu;
        try {
            fu = LocalDate.parse(freeUntil == null || freeUntil.trim().isEmpty() ? "2027-03-31" : freeUntil.trim());
        } catch (RuntimeException e) {
            fu = LocalDate.parse("2027-03-31");
        }
        this.freeUntil = fu;
        plansFile = folder == null ? null : new File(folder, "plans.properties");
        usageFile = folder == null ? null : new File(folder, "ai-usage.properties");
        load(plansFile, plans);
        load(usageFile, usage);
    }

    static KindeskPro fromEnvironment() {
        String dir = System.getenv("KINDESK_DATA");
        File folder = new File(dir == null || dir.trim().isEmpty() ? "kindesk-data" : dir.trim());
        folder.mkdirs();
        return new KindeskPro(System.getenv("KINDESK_AI_KEY"), System.getenv("KINDESK_FREE_UNTIL"), folder);
    }

    boolean launch() {
        return !LocalDate.now(KindeskAdmin.ZONE).isAfter(freeUntil);
    }

    boolean aiOn() {
        return aiKey != null;
    }

    // ------------------------------------------------------------------ plans

    /** The plan of an account ("free" for guests, unknown accounts and expired plans). */
    synchronized String planOf(String userId) {
        if (userId == null) return "free";
        String v = plans.getProperty(userId);
        if (v == null) return "free";
        String[] p = v.split("\\|");
        long until = p.length > 1 ? parseLong(p[1]) : 0;
        if (until > 0 && until < System.currentTimeMillis()) return "free";
        return p[0];
    }

    /** Owner only (from the admin panel): give an account a plan for some days, e.g. a paying school. */
    synchronized void grant(String userId, String plan, int days) {
        if ("free".equals(plan)) plans.remove(userId);
        else plans.setProperty(userId, plan + "|" + (System.currentTimeMillis() + days * 86_400_000L));
        save(plansFile, plans);
    }

    synchronized int planCount() {
        return plans.size();
    }

    /** Owner panel: accounts on each paid plan now, plans that ran out, and AI credits used this month. */
    synchronized String statsJson() {
        long now = System.currentTimeMillis();
        int care = 0, pro = 0, inst = 0, expired = 0;
        for (String k : plans.stringPropertyNames()) {
            String[] p = plans.getProperty(k).split("\\|");
            long until = p.length > 1 ? parseLong(p[1]) : 0;
            if (until > 0 && until < now) {
                expired++;
                continue;
            }
            if ("care".equals(p[0])) care++;
            else if ("pro".equals(p[0])) pro++;
            else if ("institution".equals(p[0])) inst++;
        }
        String month = LocalDate.now(KindeskAdmin.ZONE).toString().substring(0, 7);
        long credits = 0;
        int users = 0;
        for (String k : usage.stringPropertyNames()) {
            if (!k.startsWith(month + "|")) continue;
            credits += parseLong(usage.getProperty(k, "0"));
            users++;
        }
        return "{\"care\":" + care + ",\"pro\":" + pro + ",\"institution\":" + inst + ",\"expired\":" + expired
                + ",\"launch\":" + launch() + ",\"freeUntil\":\"" + freeUntil + "\",\"aiOn\":" + aiOn()
                + ",\"aiCredits\":" + credits + ",\"aiUsers\":" + users + "}";
    }

    private String meterKey(String userId, String device) {
        String month = LocalDate.now(KindeskAdmin.ZONE).toString().substring(0, 7);
        return month + "|" + (userId != null ? "u" + userId : "d" + device);
    }

    synchronized int used(String userId, String device) {
        return (int) parseLong(usage.getProperty(meterKey(userId, device), "0"));
    }

    private synchronized void spend(String userId, String device, int credits) {
        String k = meterKey(userId, device);
        usage.setProperty(k, Long.toString(parseLong(usage.getProperty(k, "0")) + credits));
        if (usage.size() > 50_000) usage.clear();
        save(usageFile, usage);
    }

    // ------------------------------------------------------------------ the two endpoints

    /** GET /api/plan: what this person has. */
    String planJson(String userId, String device) {
        String plan = planOf(userId);
        boolean launch = launch();
        boolean premium = launch || !"free".equals(plan);
        return "{\"plan\":\"" + plan + "\",\"premium\":" + premium + ",\"launch\":" + launch + ",\"freeUntil\":\""
                + freeUntil + "\",\"used\":" + used(userId, device) + ",\"limit\":" + allowance(plan, launch)
                + ",\"ai\":" + aiOn() + "}";
    }

    /** POST /api/ai: one AI action, if the plan and the month's allowance allow it. */
    String ai(String userId, String device, Map<String, String> f, String who) {
        if (!aiOn()) return error("AI is not switched on on this server yet.");
        if (device == null || !device.matches("[A-Za-z0-9-]{8,64}")) return error("Bad request.");
        if (!allowRate(who)) return error("Too many AI requests. Wait a minute.");
        String op = f.getOrDefault("op", "");
        String plan = planOf(userId);
        boolean launch = launch();
        if (!launch && "free".equals(plan) && !"translate".equals(op)) {
            return error("This is a Premium tool. See Kindesk Plans.");
        }
        int cost = "minutes".equals(op) ? COST_MINUTES : "ask".equals(op) ? COST_ASK : "translate".equals(op)
                ? COST_TRANSLATE : "doc".equals(op) ? COST_DOC : -1;
        if (cost < 0) return error("Unknown AI action.");
        int limit = allowance(plan, launch);
        int used = used(userId, device);
        if (used + cost > limit) {
            return error("This month's AI credits are used up (" + used + " of " + limit + "). Recharge with Kins "
                    + "or wait for next month.");
        }
        String text = clip(f.getOrDefault("text", ""), MAX_TEXT);
        String lang = langName(f.getOrDefault("lang", "en"));
        String out;
        try {
            switch (op) {
                case "minutes":
                    if (text.trim().length() < 40) return error("Not enough said yet to write minutes.");
                    out = chat("You are Kindesk Secretary, writing meeting minutes for an Indian team. Write in " + lang
                            + ". Use these headings: Summary (3 to 5 lines), Decisions, Action items (who, what, by "
                            + "when), Open questions. Use only what is in the transcript; never invent names, numbers "
                            + "or dates. If something is unclear, say so. Keep it short and plain.",
                            "Meeting transcript:\n" + text, 1500);
                    break;
                case "ask": {
                    String q = clip(f.getOrDefault("q", ""), 500);
                    if (q.trim().isEmpty()) return error("Type a question.");
                    out = chat("You answer questions about meetings using only the notes given. Answer in " + lang
                            + ", in 1 to 4 short sentences. If the notes do not contain the answer, say you could not "
                            + "find it in these meetings.", "Meeting notes:\n" + text + "\n\nQuestion: " + q, 400);
                    break;
                }
                case "doc": {
                    // Read a paper or a phone screen (Sarvam Vision), then explain it simply and warn about scams.
                    byte[] img;
                    try {
                        img = java.util.Base64.getDecoder().decode(f.getOrDefault("img", "").trim());
                    } catch (IllegalArgumentException e) {
                        return error("Bad picture. Try again.");
                    }
                    if (img.length < 1500 || img.length > 1_500_000) return error("Send a clear photo (under 1.5 MB).");
                    String read = readDocument(img, langCode(f.getOrDefault("lang", "en")));
                    if (read == null || read.trim().length() < 4) {
                        return error("No writing found. Hold the paper flat, in good light, and try again.");
                    }
                    out = chat("You help Indian families understand papers, bills, letters, messages and phone screens. "
                            + "Write in " + lang + ", in short plain lines anyone can follow:\n1) What this is.\n"
                            + "2) Important details: amounts, dates, due dates, names of companies or offices. Show "
                            + "only the last 4 digits of any account, card or Aadhaar number.\n3) What to do next.\n"
                            + "If it asks for an OTP, PIN, password, card details, a KYC update through a link, money "
                            + "to an unknown person, or threatens arrest, blocking or a fine, START with a clear warning "
                            + "that it looks like a scam and that no bank or police asks for an OTP. Use only what is "
                            + "written; never invent.", "Text read from the picture:\n" + clip(read, 6000), 700);
                    break;
                }
                default:
                    out = translate(clip(text, 1000), langCode(f.getOrDefault("to", "en")));
                    break;
            }
        } catch (IOException e) {
            return error("The AI service did not answer. Try again in a moment.");
        }
        if (out == null || out.trim().isEmpty()) return error("The AI service gave an empty answer. Try again.");
        spend(userId, device, cost);
        return "{\"ok\":true,\"text\":" + quote(out.trim()) + ",\"used\":" + (used + cost) + ",\"limit\":" + limit + "}";
    }

    private synchronized boolean allowRate(String who) {
        long now = System.currentTimeMillis();
        long[] r = rate.get(who);
        if (r == null || now - r[1] > 60_000) {
            if (rate.size() > 5000) rate.clear();
            r = new long[] {0, now};
            rate.put(who, r);
        }
        return ++r[0] <= 40;
    }

    // ------------------------------------------------------------------ Sarvam AI

    private String chat(String system, String user, int maxTokens) throws IOException {
        String body = "{\"model\":\"sarvam-105b\",\"max_tokens\":" + maxTokens + ",\"temperature\":0.3,\"messages\":["
                + "{\"role\":\"system\",\"content\":" + quote(system) + "},"
                + "{\"role\":\"user\",\"content\":" + quote(user) + "}]}";
        String json = post("/v1/chat/completions", body);
        int choices = json.indexOf("\"choices\"");
        int msg = choices < 0 ? -1 : json.indexOf("\"message\"", choices);
        return msg < 0 ? null : stringField(json, "content", msg);
    }

    private String translate(String text, String target) throws IOException {
        String body = "{\"input\":" + quote(text) + ",\"source_language_code\":\"auto\",\"target_language_code\":\""
                + target + "\",\"model\":\"mayura:v1\",\"mode\":\"formal\"}";
        return stringField(post("/translate", body), "translated_text", 0);
    }

    /** Sarvam Document AI: send the picture, wait for the job, return all the text it read. */
    private String readDocument(byte[] jpeg, String langCode) throws IOException {
        String boundary = "----kindesk" + Long.toHexString(System.nanoTime());
        ByteArrayOutputStream b = new ByteArrayOutputStream(jpeg.length + 1024);
        String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"language\"\r\n\r\n" + langCode
                + "\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"output_format\"\r\n\r\nmd\r\n"
                + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"content_type\"\r\n\r\nmixed\r\n"
                + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"page.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n";
        b.write(head.getBytes(StandardCharsets.UTF_8));
        b.write(jpeg);
        b.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        String created = send("POST", "/doc-ai/v1/job/parse", "multipart/form-data; boundary=" + boundary,
                b.toByteArray());
        String job = stringField(created, "job_id", 0);
        if (job == null || !job.matches("[A-Za-z0-9_.:-]{1,128}")) throw new IOException("no job");
        long until = System.currentTimeMillis() + 80_000;
        boolean done = false;
        while (System.currentTimeMillis() < until) {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("stopped");
            }
            String st = send("GET", "/doc-ai/v1/job/" + job + "/status", null, null);
            String state = stringField(st, "status", 0);
            if (state == null) state = stringField(st, "job_state", 0);
            state = state == null ? "" : state.toLowerCase(java.util.Locale.ROOT);
            if (state.equals("completed") || state.equals("partially_completed")) {
                done = true;
                break;
            }
            if (state.equals("failed") || state.equals("rejected")) throw new IOException("read failed");
        }
        if (!done) throw new IOException("too slow");
        return allText(send("GET", "/doc-ai/v1/job/" + job + "/results", null, null));
    }

    /** Every "text" (or "content" / "markdown") string in a JSON answer, one per line. */
    static String allText(String json) {
        StringBuilder out = new StringBuilder();
        for (String key : new String[] {"text", "content", "markdown"}) {
            int at = 0;
            while (true) {
                int k = json.indexOf("\"" + key + "\"", at);
                if (k < 0) break;
                String v = stringField(json, key, k);
                if (v != null && !v.trim().isEmpty()) out.append(v.trim()).append('\n');
                at = k + key.length() + 2;
                if (out.length() > 12_000) break;
            }
            if (out.length() > 0) break;
        }
        return out.toString();
    }

    private String send(String method, String path, String type, byte[] body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(AI_BASE + path).openConnection();
        try {
            c.setConnectTimeout(15_000);
            c.setReadTimeout(60_000);
            c.setRequestMethod(method);
            c.setRequestProperty("api-subscription-key", aiKey);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", type);
                try (OutputStream o = c.getOutputStream()) {
                    o.write(body);
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String resp = in == null ? "" : read(in);
            if (code >= 400) throw new IOException("AI service " + code);
            return resp;
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------------ Scam Radar family alerts

    /**
     * A tiny mailbox: a phone leaves a locked note for its circle, the family's phones pick it up and it is
     * deleted. The key and the note are made from the circle's private code on the phones, so the server can
     * neither read the note nor tell who it is for. Kept in memory for 24 hours at most.
     */
    private final Map<String, java.util.ArrayDeque<String[]>> mail = new HashMap<>();

    synchronized String alert(Map<String, String> f, String who) {
        if (!allowRate("alert:" + who)) return error("Too many requests.");
        long now = System.currentTimeMillis();
        mail.values().removeIf(q -> {
            q.removeIf(m -> now - Long.parseLong(m[0]) > 24 * 3600_000L);
            return q.isEmpty();
        });
        String op = f.getOrDefault("op", "");
        if ("put".equals(op)) {
            String k = f.getOrDefault("k", "");
            String note = f.getOrDefault("note", "");
            if (!k.matches("[0-9a-f]{64}") || note.isEmpty() || note.length() > 4000
                    || !note.matches("[A-Za-z0-9+/=]+")) return error("Bad request.");
            if (mail.size() > 50_000) return error("Busy. Try later.");
            java.util.ArrayDeque<String[]> q = mail.computeIfAbsent(k, x -> new java.util.ArrayDeque<>());
            if (q.size() >= 20) q.removeFirst();
            q.addLast(new String[] {Long.toString(now), note});
            return "{\"ok\":true}";
        }
        if ("get".equals(op)) {
            StringBuilder b = new StringBuilder("{\"ok\":true,\"notes\":[");
            boolean first = true;
            String[] keys = f.getOrDefault("ks", "").split(",");
            if (keys.length > 30) return error("Bad request.");
            for (String k : keys) {
                if (!k.matches("[0-9a-f]{64}")) continue;
                java.util.ArrayDeque<String[]> q = mail.remove(k);
                if (q == null) continue;
                for (String[] m : q) {
                    b.append(first ? "" : ",").append("{\"k\":\"").append(k).append("\",\"at\":").append(m[0])
                            .append(",\"note\":\"").append(m[1]).append("\"}");
                    first = false;
                }
            }
            return b.append("]}").toString();
        }
        return error("Unknown request.");
    }

    private String post(String path, String json) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(AI_BASE + path).openConnection();
        try {
            c.setConnectTimeout(15_000);
            c.setReadTimeout(90_000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("api-subscription-key", aiKey);
            try (OutputStream o = c.getOutputStream()) {
                o.write(json.getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String resp = in == null ? "" : read(in);
            if (code >= 400) throw new IOException("AI service " + code);
            return resp;
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------------ small helpers

    private static String langName(String code) {
        return code.startsWith("mr") ? "Marathi" : code.startsWith("hi") ? "Hindi" : "English";
    }

    private static String langCode(String code) {
        return code.startsWith("mr") ? "mr-IN" : code.startsWith("hi") ? "hi-IN" : "en-IN";
    }

    static String error(String m) {
        return "{\"ok\":false,\"error\":" + quote(m) + "}";
    }

    private static String clip(String s, int max) {
        return s == null ? "" : s.length() > max ? s.substring(s.length() - max) : s;
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\r':
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                default:
                    if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
                    else b.append(ch);
            }
        }
        return b.append('"').toString();
    }

    /** The string value of "name" at or after {@code from} in a JSON text, unescaped (null if missing). */
    static String stringField(String json, String name, int from) {
        int k = json.indexOf("\"" + name + "\"", from);
        if (k < 0) return null;
        int colon = json.indexOf(':', k + name.length() + 2);
        if (colon < 0) return null;
        int i = colon + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
        if (i >= json.length() || json.charAt(i) != '"') return null;
        StringBuilder b = new StringBuilder();
        for (i++; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (ch == '"') return b.toString();
            if (ch == '\\' && i + 1 < json.length()) {
                char e = json.charAt(++i);
                switch (e) {
                    case 'n':
                        b.append('\n');
                        break;
                    case 't':
                        b.append('\t');
                        break;
                    case 'r':
                        break;
                    case 'u':
                        if (i + 4 < json.length()) {
                            b.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                            i += 4;
                        }
                        break;
                    default:
                        b.append(e);
                }
            } else {
                b.append(ch);
            }
        }
        return null;
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
            if (b.size() > 2_000_000) break;
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static void load(File f, Properties p) {
        if (f == null || !f.exists()) return;
        try (InputStream in = new FileInputStream(f)) {
            p.load(in);
        } catch (IOException ignored) {
            // Start empty.
        }
    }

    private static void save(File f, Properties p) {
        if (f == null) return;
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            p.store(out, "Kindesk");
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(f)) tmp.delete();
    }
}
