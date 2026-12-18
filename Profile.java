package app.kindesk;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.net.Uri;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * The person's own profile on this device: photo, "about me" line and app-lock setting.
 *
 * Privacy: the photo is copied into the app's private storage (no other app can read it), shrunk to a
 * small square, and never uploaded. Removing it deletes the file. "Delete everything on this phone"
 * removes the profile, circle, history and sign-in.
 */
final class Profile {

    private static final String PHOTO = "kindesk-profile.jpg";
    private static final int SIZE = 320;

    private Profile() {
    }

    static File photoFile(Context c) {
        return new File(c.getFilesDir(), PHOTO);
    }

    static boolean hasPhoto(Context c) {
        return photoFile(c).exists();
    }

    /** The photo as a circle of the given size in pixels, or null. */
    static Bitmap circlePhoto(Context c, int px) {
        File f = photoFile(c);
        if (!f.exists()) return null;
        Bitmap b = BitmapFactory.decodeFile(f.getPath());
        if (b == null) return null;
        Bitmap scaled = Bitmap.createScaledBitmap(b, px, px, true);
        Bitmap out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        cv.drawCircle(px / 2f, px / 2f, px / 2f, p);
        return out;
    }

    /** Copies a picked picture in as a small centred square. Returns false if it could not be read. */
    static boolean savePhoto(Context c, Uri uri) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) return false;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 1;
            Bitmap src = BitmapFactory.decodeStream(in, null, o);
            if (src == null) return false;
            int side = Math.min(src.getWidth(), src.getHeight());
            Bitmap sq = Bitmap.createBitmap(src, (src.getWidth() - side) / 2, (src.getHeight() - side) / 2, side, side);
            Bitmap small = Bitmap.createScaledBitmap(sq, SIZE, SIZE, true);
            File tmp = new File(c.getFilesDir(), PHOTO + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                small.compress(Bitmap.CompressFormat.JPEG, 88, out);
            }
            return tmp.renameTo(photoFile(c));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return false;
        }
    }

    static void removePhoto(Context c) {
        //noinspection ResultOfMethodCallIgnored
        photoFile(c).delete();
    }

    static String about(Context c) {
        String a = c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).getString("about", "");
        return a == null ? "" : a;
    }

    static void setAbout(Context c, String about) {
        String a = about == null ? "" : about.replace('\n', ' ').trim();
        if (a.length() > 60) a = a.substring(0, 60);
        c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit().putString("about", a).apply();
    }

    /**
     * Off by default: only people in this phone's circle may tap or type on it; anyone else may only watch.
     * Shops, colleges and Fleet phones can switch it on (after the screen lock), knowing the risk.
     */
    static boolean outsideControl(Context c) {
        return c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).getBoolean("outside_control", false);
    }

    static void setOutsideControl(Context c, boolean on) {
        c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit().putBoolean("outside_control", on).apply();
    }

    static boolean appLock(Context c) {
        return c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).getBoolean("app_lock", false);
    }

    static void setAppLock(Context c, boolean on) {
        c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit().putBoolean("app_lock", on).apply();
    }

    /** True if the phone has a screen lock (PIN, pattern, password or fingerprint) that can protect Kindesk. */
    static boolean phoneHasLock(Context c) {
        android.app.KeyguardManager km = (android.app.KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceSecure();
    }

    /** Deletes everything Kindesk keeps on this phone: profile, photo, circle, meetings, history and sign-in. */
    static void wipeAll(Context c) {
        File[] files = c.getFilesDir().listFiles();
        if (files != null) {
            for (File f : files) deleteTree(f);
        }
        c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit().clear().apply();
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
