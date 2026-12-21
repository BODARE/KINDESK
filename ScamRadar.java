package app.kindesk;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Base64;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Scam Radar: when a scam-like moment happens on this phone (someone outside the family asks to control it, or
 * the screen is shared during a phone call), everyone in this phone's circle gets an alert on their phone.
 *
 * Privacy: the note is locked with the private circle code that only the two phones know. The server only
 * keeps a random-looking box name and a locked note for at most 24 hours, and cannot read either.
 */
public class ScamRadar extends BroadcastReceiver {

    static final String ACTION_CHECK = "app.kindesk.SCAM_CHECK";
    private static final String CHANNEL = "kindesk-scam-radar";
    private static final long EVERY = 15 * 60_000L;

    /** Sends a locked alert to every person in this phone's circle (in the background). */
    static void tellFamily(Context context, String server, String what) {
        Context c = context.getApplicationContext();
        List<Circle.Person> circle = Circle.load(c);
        if (circle.isEmpty()) return;
        SharedPreferences p = c.getSharedPreferences("kindesk", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (now - p.getLong("scam_sent_at", 0) < 60_000L) return; // one alert a minute at most
        p.edit().putLong("scam_sent_at", now).apply();
        String me = p.getString("name", "");
        String text = (me == null || me.trim().isEmpty() ? "Kindesk" : me.trim()) + "\n" + what + "\n" + now;
        new Thread(() -> {
            for (Circle.Person person : circle) {
                try {
                    String body = "op=put&k=" + box(person.code) + "&note="
                            + URLEncoder.encode(lock(person.code, text), "UTF-8");
                    Plans.call(c, server, "POST", "/api/alert", body);
                } catch (Exception ignored) {
                    // No internet: nothing more to do.
                }
            }
        }, "kindesk-scam-radar").start();
    }

    /** Picks up alerts for this phone from everyone in its circle and shows them. */
    static void check(Context context, String server) {
        Context c = context.getApplicationContext();
        List<Circle.Person> circle = Circle.load(c);
        if (circle.isEmpty() || !Tools.on(c, "scamradar")) return;
        try {
            StringBuilder ks = new StringBuilder();
            for (Circle.Person p : circle) ks.append(ks.length() > 0 ? "," : "").append(box(p.code));
            String json = Plans.call(c, server, "POST", "/api/alert", "op=get&ks=" + ks);
            int at = 0;
            while (true) {
                int k = json.indexOf("\"k\":\"", at);
                if (k < 0) break;
                String key = json.substring(k + 5, json.indexOf('"', k + 5));
                int n = json.indexOf("\"note\":\"", k);
                if (n < 0) break;
                String note = json.substring(n + 8, json.indexOf('"', n + 8));
                at = n + 8;
                for (Circle.Person p : circle) {
                    if (!box(p.code).equals(key)) continue;
                    String text = unlock(p.code, note);
                    if (text != null) show(c, p, text);
                }
            }
        } catch (Exception ignored) {
            // Try again next time.
        }
    }

    private static void show(Context c, Circle.Person who, String text) {
        String[] parts = text.split("\n", 3);
        String what = parts.length > 1 ? parts[1] : text;
        long at = parts.length > 2 ? parseLong(parts[2]) : System.currentTimeMillis();
        String time = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.ENGLISH).format(new java.util.Date(at));
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Scam Radar", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Alerts when a scam-like moment happens on a family member's phone");
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(c, 9, new Intent(c, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String title = "\u26A0 " + Lang.t("Scam Radar: {name}", who.name);
        nm.notify(("scam" + who.code).hashCode(), new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_kindesk_small)
                .setContentTitle(title)
                .setContentText(what + " (" + time + ")")
                .setStyle(new Notification.BigTextStyle().bigText(what + " (" + time + ")\n"
                        + Lang.t("Call them now and check. Never let anyone share an OTP.")))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }

    // ------------------------------------------------------------------ the 15-minute check

    @Override
    public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        PendingResult done = goAsync();
        new Thread(() -> {
            try {
                String s = c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).getString("server", "");
                check(c, s == null || s.trim().isEmpty() ? Room.DEFAULT_SERVER : s);
            } finally {
                done.finish();
            }
        }, "kindesk-scam-check").start();
    }

    /** Turns the regular check on (when there is a circle and the tool is on) or off. */
    static void schedule(Context context) {
        Context c = context.getApplicationContext();
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 21, new Intent(c, ScamRadar.class).setAction(ACTION_CHECK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (Circle.load(c).isEmpty() || !Tools.on(c, "scamradar")) {
            am.cancel(pi);
            return;
        }
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + EVERY, EVERY, pi);
    }

    // ------------------------------------------------------------------ locking

    private static byte[] sha(String s) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
    }

    /** The mailbox name for one circle code: the server cannot turn it back into the code. */
    static String box(String code) throws Exception {
        byte[] h = sha("kindesk-alert-box:" + code);
        StringBuilder b = new StringBuilder();
        for (byte x : h) b.append(String.format("%02x", x));
        return b.toString();
    }

    static String lock(String code, String text) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
        ci.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sha("kindesk-alert-key:" + code), "AES"),
                new GCMParameterSpec(128, iv));
        byte[] sealed = ci.doFinal(text.getBytes(StandardCharsets.UTF_8));
        byte[] all = new byte[12 + sealed.length];
        System.arraycopy(iv, 0, all, 0, 12);
        System.arraycopy(sealed, 0, all, 12, sealed.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    static String unlock(String code, String note) {
        try {
            byte[] all = Base64.decode(note, Base64.NO_WRAP);
            if (all.length < 29) return null;
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.DECRYPT_MODE, new SecretKeySpec(sha("kindesk-alert-key:" + code), "AES"),
                    new GCMParameterSpec(128, all, 0, 12));
            return new String(ci.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (RuntimeException e) {
            return System.currentTimeMillis();
        }
    }
}
