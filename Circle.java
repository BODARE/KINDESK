package app.kindesk;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/**
 * The family circle: people saved on this phone, each with a private code that both of you keep.
 *
 * The code is the same kind of code as a meeting code: it locks everything sent between you, and the
 * Kindesk server never sees it. It stays only on the two phones (in the app's private storage). Being in
 * someone's circle never lets you control their phone: they still tap Allow every time.
 */
final class Circle {

    /** Avatar colours (background, letter) so each person is easy to recognise. */
    static final int[][] COLORS = {
            {0xFFFFB36B, 0xFF3B1E00},
            {0xFF7FE7DC, 0xFF053A35},
            {0xFFFFE08A, 0xFF3A2C00},
            {0xFFB9C8FF, 0xFF0E2266},
            {0xFFFFB3C7, 0xFF4A0B1E},
            {0xFFC6F0A0, 0xFF1F3A05},
    };
    static final int MAX = 24;

    static final class Person {
        String name;
        String code;
        int color;
        long lastUsed;

        int bg() {
            return COLORS[Math.floorMod(color, COLORS.length)][0];
        }

        int fg() {
            return COLORS[Math.floorMod(color, COLORS.length)][1];
        }

        String initial() {
            String n = name.trim();
            if (n.isEmpty()) return "?";
            return n.substring(0, n.offsetByCodePoints(0, 1)).toUpperCase();
        }
    }

    private Circle() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("kindesk", Context.MODE_PRIVATE);
    }

    /** True if this room code is the private code of someone in this phone's circle. */
    static boolean isCircleCode(Context c, String code) {
        if (code == null) return false;
        for (Person p : load(c)) if (code.equals(p.code)) return true;
        return false;
    }

    static List<Person> load(Context c) {
        List<Person> out = new ArrayList<>();
        String raw = prefs(c).getString("circle", "");
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] f = line.split("\t");
            if (f.length < 3) continue;
            Person p = new Person();
            p.name = f[0];
            p.code = f[1];
            try {
                p.color = Integer.parseInt(f[2]);
                p.lastUsed = f.length > 3 ? Long.parseLong(f[3]) : 0;
            } catch (NumberFormatException e) {
                continue;
            }
            if (Room.findCode(p.code) != null && !p.name.isEmpty()) out.add(p);
        }
        return out;
    }

    static void save(Context c, List<Person> people) {
        StringBuilder sb = new StringBuilder();
        for (Person p : people) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(clean(p.name)).append('\t').append(p.code).append('\t').append(p.color)
                    .append('\t').append(p.lastUsed);
        }
        prefs(c).edit().putString("circle", sb.toString()).apply();
    }

    /** Adds someone. With no code, a new private code is made (to send to them once). */
    static Person add(Context c, String name, String code) {
        List<Person> all = load(c);
        if (all.size() >= MAX) return null;
        Person p = new Person();
        p.name = clean(name);
        if (p.name.isEmpty()) return null;
        String found = code == null ? null : Room.findCode(code);
        if (code != null && found == null) return null;
        p.code = found != null ? found : SecureChannel.newCode();
        p.color = all.size();
        p.lastUsed = System.currentTimeMillis();
        all.add(p);
        save(c, all);
        return p;
    }

    static void remove(Context c, Person gone) {
        List<Person> all = load(c);
        all.removeIf(p -> p.code.equals(gone.code) && p.name.equals(gone.name));
        save(c, all);
    }

    static void touch(Context c, Person used) {
        List<Person> all = load(c);
        for (Person p : all) {
            if (p.code.equals(used.code)) p.lastUsed = System.currentTimeMillis();
        }
        save(c, all);
    }

    static void rename(Context c, Person who, String name) {
        List<Person> all = load(c);
        for (Person p : all) {
            if (p.code.equals(who.code)) p.name = clean(name);
        }
        save(c, all);
    }

    /** The message that invites someone into your circle (they type or paste the code once). */
    static String inviteText(String myName, String code) {
        String me = myName == null || myName.trim().isEmpty() ? "I" : myName.trim();
        return me + " added you to their Kindesk circle.\n\n"
                + "1. Install Kindesk: https://kindesk.onrender.com/get\n"
                + "2. Open Kindesk, tap + Add in Your circle, choose \"I have a code\" and type: " + code + "\n\n"
                + "Keep this code private. Even with it, nobody can control your phone unless you tap Allow.";
    }

    private static String clean(String s) {
        if (s == null) return "";
        String t = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        return t.length() > 30 ? t.substring(0, 30) : t;
    }
}
