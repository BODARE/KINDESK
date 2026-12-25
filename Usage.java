package app.kindesk;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

/**
 * Usage counts for the owner's dashboard: how many minutes this app spent in meetings, help and Fleet, and how
 * often each tool was used. Only numbers, sent with the next plan check under this app's random id, then
 * cleared here. Never names, codes, screens, voices or messages. The person can turn it off in Profile.
 */
final class Usage {

    private static final String FILE = "kindesk_usage";

    private Usage() {
    }

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static boolean sharing(Context c) {
        return c.getApplicationContext().getSharedPreferences("kindesk", Context.MODE_PRIVATE)
                .getBoolean("usage_share", true);
    }

    static void setSharing(Context c, boolean on) {
        c.getApplicationContext().getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit()
                .putBoolean("usage_share", on).apply();
        if (!on) p(c).edit().clear().apply();
    }

    /** One use of a tool, e.g. count(c, "ai_minutes"). */
    static void count(Context c, String feature) {
        if (c == null || !sharing(c)) return;
        String k = "f." + feature;
        SharedPreferences s = p(c);
        s.edit().putLong(k, s.getLong(k, 0) + 1).apply();
    }

    /** Time spent, e.g. time(c, "meeting", 125_000). Kept in milliseconds, sent in whole minutes. */
    static void time(Context c, String kind, long ms) {
        if (c == null || ms <= 0 || !sharing(c)) return;
        String k = "t." + kind;
        SharedPreferences s = p(c);
        s.edit().putLong(k, s.getLong(k, 0) + Math.min(ms, 12 * 3600_000L)).apply();
    }

    /** What to send now: "m.meeting=12,f.ai_minutes=2" (minutes and counts). */
    static String pending(Context c) {
        if (!sharing(c)) return "";
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, ?> e : p(c).getAll().entrySet()) {
            if (!(e.getValue() instanceof Long)) continue;
            long v = (Long) e.getValue();
            String k = e.getKey();
            if (k.startsWith("t.")) {
                v = v / 60_000L;
                k = "m." + k.substring(2);
            }
            if (v <= 0 || b.length() > 900) continue;
            b.append(b.length() > 0 ? "," : "").append(k).append('=').append(v);
        }
        return b.toString();
    }

    /** The server took it: take away what was sent (keep what came in meanwhile, and leftover seconds). */
    static void sent(Context c, String what) {
        if (what == null || what.isEmpty()) return;
        SharedPreferences s = p(c);
        SharedPreferences.Editor e = s.edit();
        for (String pair : what.split(",")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            String k = pair.substring(0, eq);
            long v;
            try {
                v = Long.parseLong(pair.substring(eq + 1));
            } catch (NumberFormatException x) {
                continue;
            }
            if (k.startsWith("m.")) {
                String tk = "t." + k.substring(2);
                e.putLong(tk, Math.max(0, s.getLong(tk, 0) - v * 60_000L));
            } else {
                e.putLong(k, Math.max(0, s.getLong(k, 0) - v));
            }
        }
        e.apply();
    }
}
