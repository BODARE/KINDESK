package app.kindesk;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Updates Kindesk from inside the app when it was installed from GitHub (not from the Play Store,
 * which updates apps itself). The download is the same fixed link every time:
 * https://github.com/BODARE/KINDESK/releases/latest/download/Kindesk.apk
 *
 * Android always asks the person to confirm an update; nothing installs silently.
 */
final class Updater {

    static final String LATEST_API = "https://api.github.com/repos/BODARE/KINDESK/releases/latest";
    static final String APK_URL = "https://github.com/BODARE/KINDESK/releases/latest/download/Kindesk.apk";

    private Updater() {
    }

    /** The build number of this app ("1.0.22" → 22), or -1. */
    static int myBuild(Context c) {
        try {
            String v = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            Matcher m = Pattern.compile("(\\d+)$").matcher(v == null ? "" : v);
            return m.find() ? Integer.parseInt(m.group(1)) : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    /** True when the Play Store installed this app (then the Play Store does the updates). */
    static boolean fromPlayStore(Context c) {
        try {
            String installer;
            if (Build.VERSION.SDK_INT >= 30) {
                installer = c.getPackageManager().getInstallSourceInfo(c.getPackageName()).getInstallingPackageName();
            } else {
                installer = c.getPackageManager().getInstallerPackageName(c.getPackageName());
            }
            return "com.android.vending".equals(installer);
        } catch (Exception e) {
            return false;
        }
    }

    /** Looks for a newer build in the background; if there is one, offers to update. */
    static void checkSoon(Activity a, boolean tellIfNone) {
        if (fromPlayStore(a)) return;
        int mine = myBuild(a);
        Thread t = new Thread(() -> {
            int latest = latestBuild();
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (latest > mine && mine > 0) {
                    offer(a, latest);
                } else if (tellIfNone) {
                    Toast.makeText(a, latest < 0 ? "Could not check for updates. Check the internet."
                            : "Kindesk is up to date (build " + mine + ").", Toast.LENGTH_LONG).show();
                }
            });
        }, "kindesk-update-check");
        t.setDaemon(true);
        t.start();
    }

    /** The newest build number on GitHub ("build-23" → 23), or -1. */
    static int latestBuild() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(LATEST_API).openConnection();
            c.setConnectTimeout(15_000);
            c.setReadTimeout(15_000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            if (c.getResponseCode() != 200) return -1;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && out.size() < 1_000_000) out.write(buf, 0, n);
            }
            Matcher m = Pattern.compile("\"tag_name\"\\s*:\\s*\"build-(\\d+)\"")
                    .matcher(new String(out.toByteArray(), StandardCharsets.UTF_8));
            return m.find() ? Integer.parseInt(m.group(1)) : -1;
        } catch (Exception e) {
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void offer(Activity a, int latest) {
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("New Kindesk version"))
                .setMessage(Lang.t("A newer version is ready. Update now? Your meetings, history and settings stay.")
                        + "\n\n(build " + myBuild(a) + " → " + latest + ")")
                .setPositiveButton(Lang.t("Update"), (d, w) -> start(a))
                .setNegativeButton(Lang.t("Later"), null)
                .show();
    }

    /** Downloads the newest APK and opens Android's installer for it. */
    static void start(Activity a) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a)
                    .setTitle(Lang.t("Allow updates"))
                    .setMessage(Lang.t("Android needs your permission once so Kindesk can install its own updates. "
                            + "Switch on \"Allow from this source\", then come back and tap Update again."))
                    .setPositiveButton(Lang.t("Open settings"), (d, w) -> {
                        try {
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (RuntimeException e) {
                            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(APK_URL)));
                        }
                    })
                    .setNegativeButton(Lang.t("Not now"), null)
                    .show();
            return;
        }
        Context app = a.getApplicationContext();
        DownloadManager dm = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(APK_URL)));
            return;
        }
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(APK_URL))
                .setTitle("Kindesk update")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(app, null, "Kindesk-update.apk");
        long id = dm.enqueue(r);
        Toast.makeText(a, Lang.t("Downloading the update…"), Toast.LENGTH_LONG).show();
        BroadcastReceiver done = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return;
                try {
                    app.unregisterReceiver(this);
                } catch (RuntimeException ignored) {
                    // Already removed.
                }
                Uri file = dm.getUriForDownloadedFile(id);
                if (file == null) {
                    Toast.makeText(app, "Update download failed. Try again.", Toast.LENGTH_LONG).show();
                    return;
                }
                Intent install = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(file, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    app.startActivity(install);
                } catch (RuntimeException e) {
                    Toast.makeText(app, "Open the downloaded Kindesk update from your notifications.", Toast.LENGTH_LONG).show();
                }
            }
        };
        IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(done, f, Context.RECEIVER_EXPORTED);
        } else {
            app.registerReceiver(done, f);
        }
    }
}
