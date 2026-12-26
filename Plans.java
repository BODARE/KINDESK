package app.kindesk;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Kindesk Plans on the phone: asks the server which plan this person has (the server decides; the phone only
 * remembers the last answer to show it), and sends AI requests. A random id stands for this phone, never the
 * phone number or email.
 */
final class Plans {

    static final String FREE = "free";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("kindesk", Context.MODE_PRIVATE);
    }

    static String device(Context c) {
        String id = prefs(c).getString("device_id", null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            prefs(c).edit().putString("device_id", id).apply();
        }
        return id;
    }

    /** For the owner's install counts: platform, app version, Android version, phone brand, app language. */
    static String appInfo(Context c) {
        String v = "";
        try {
            v = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
            // Unknown.
        }
        return "android|" + v + "|" + android.os.Build.VERSION.RELEASE + "|" + android.os.Build.MANUFACTURER + "|"
                + Lang.current() + "|" + android.os.Build.MODEL;
    }

    static String plan(Context c) {
        return prefs(c).getString("plan", FREE);
    }

    /** Premium tools allowed: during the launch offer everyone, after it only paid plans. */
    static boolean premium(Context c) {
        return prefs(c).getBoolean("plan_premium", true);
    }

    static boolean launch(Context c) {
        return prefs(c).getBoolean("plan_launch", true);
    }

    static String freeUntil(Context c) {
        return prefs(c).getString("plan_free_until", "2027-03-31");
    }

    static int used(Context c) {
        return prefs(c).getInt("ai_used", 0);
    }

    static int limit(Context c) {
        return prefs(c).getInt("ai_limit", 100);
    }

    static boolean aiOn(Context c) {
        return prefs(c).getBoolean("ai_on", false);
    }

    static String planName(String plan) {
        switch (plan) {
            case "care":
                return "Kindesk Care";
            case "pro":
                return "Kindesk Pro";
            case "institution":
                return "Institution";
            default:
                return "Free";
        }
    }

    /** Refreshes the plan from the server in the background, then runs {@code done} (may be null). */
    static void refresh(Context c, String server, Runnable done) {
        Context app = c.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                String usage = Usage.pending(app);
                String json = call(app, server, "GET", "/api/plan" + (usage.isEmpty() ? ""
                        : "?u=" + URLEncoder.encode(usage, "UTF-8")), null);
                if (json.contains("\"plan\"")) Usage.sent(app, usage);
                SharedPreferences.Editor e = prefs(app).edit();
                e.putString("plan", field(json, "plan", FREE));
                e.putBoolean("plan_premium", "true".equals(raw(json, "premium")));
                e.putBoolean("plan_launch", "true".equals(raw(json, "launch")));
                e.putString("plan_free_until", field(json, "freeUntil", "2027-03-31"));
                e.putInt("ai_used", num(raw(json, "used"), 0));
                e.putInt("ai_limit", num(raw(json, "limit"), 100));
                e.putBoolean("ai_on", "true".equals(raw(json, "ai")));
                e.apply();
            } catch (Exception ignored) {
                // Keep the last known plan.
            }
            if (done != null) done.run();
        }, "kindesk-plan");
        t.setDaemon(true);
        t.start();
    }

    /**
     * One AI action (blocking: call away from the screen thread). Returns {ok, text-or-error}.
     * op: minutes (text, lang), ask (text, q, lang), translate (text, to).
     */
    /** Document reader: a photo of a paper or a screen, read and explained in the person's language. */
    static String[] doc(Context c, String server, String lang, String jpegBase64) {
        try {
            String body = "op=doc&device=" + enc(device(c)) + "&lang=" + enc(lang == null ? "en" : lang)
                    + "&img=" + enc(jpegBase64);
            String json = call(c, server, "POST", "/api/ai", body);
            if ("true".equals(raw(json, "ok"))) {
                int used = num(raw(json, "used"), -1);
                if (used >= 0) prefs(c).edit().putInt("ai_used", used).putInt("ai_limit", num(raw(json, "limit"), 100)).apply();
                return new String[] {"ok", KindeskJson.str(json, "text")};
            }
            String err = KindeskJson.str(json, "error");
            return new String[] {"error", err == null ? "The AI did not answer." : err};
        } catch (Exception e) {
            return new String[] {"error", "Could not reach the Kindesk server. Check the internet."};
        }
    }

    static String[] ai(Context c, String server, String op, String text, String q, String lang, String to) {
        try {
            String body = "op=" + enc(op) + "&device=" + enc(device(c)) + "&text=" + enc(text == null ? "" : text)
                    + "&q=" + enc(q == null ? "" : q) + "&lang=" + enc(lang == null ? "en" : lang)
                    + "&to=" + enc(to == null ? "en" : to);
            String json = call(c, server, "POST", "/api/ai", body);
            if ("true".equals(raw(json, "ok"))) {
                int used = num(raw(json, "used"), -1);
                if (used >= 0) prefs(c).edit().putInt("ai_used", used).putInt("ai_limit", num(raw(json, "limit"), 100)).apply();
                return new String[] {"ok", KindeskJson.str(json, "text")};
            }
            String err = KindeskJson.str(json, "error");
            return new String[] {"error", err == null ? "The AI did not answer." : err};
        } catch (Exception e) {
            return new String[] {"error", "Could not reach the Kindesk server. Check the internet."};
        }
    }

    static String call(Context c, String server, String method, String path, String form) throws Exception {
        URI u = URI.create(WebSocket.normalizeUrl(server.trim()));
        String scheme = "wss".equalsIgnoreCase(u.getScheme()) ? "https" : "http";
        String port = u.getPort() > 0 ? ":" + u.getPort() : "";
        HttpURLConnection h = (HttpURLConnection) new URL(scheme + "://" + u.getHost() + port + path).openConnection();
        try {
            h.setConnectTimeout(30_000);
            h.setReadTimeout(120_000);
            h.setRequestMethod(method);
            h.setRequestProperty("X-Device", device(c));
            h.setRequestProperty("X-App", appInfo(c));
            Account acc = Account.load(c.getFilesDir());
            if (acc != null && acc.token() != null) h.setRequestProperty("Authorization", "Bearer " + acc.token());
            if (form != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (OutputStream o = h.getOutputStream()) {
                    o.write(form.getBytes(StandardCharsets.UTF_8));
                }
            }
            InputStream in = h.getResponseCode() >= 400 ? h.getErrorStream() : h.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                in.close();
            }
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            h.disconnect();
        }
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    private static String field(String json, String name, String def) {
        String v = KindeskJson.str(json, name);
        return v == null ? def : v;
    }

    /** A bare (unquoted) JSON value: true, false or a number. */
    private static String raw(String json, String name) {
        int k = json.indexOf("\"" + name + "\"");
        if (k < 0) return null;
        int colon = json.indexOf(':', k);
        if (colon < 0) return null;
        int i = colon + 1;
        while (i < json.length() && json.charAt(i) == ' ') i++;
        int j = i;
        while (j < json.length() && ",}".indexOf(json.charAt(j)) < 0) j++;
        return json.substring(i, j).trim();
    }

    private static int num(String s, int d) {
        try {
            return s == null ? d : Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return d;
        }
    }

    private Plans() {
    }
}
