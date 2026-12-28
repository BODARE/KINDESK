package app.kindesk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.Locale;

/**
 * Phone check: what remote help needs on this phone, and the right settings page for each brand.
 * Phone brands change Android to save battery; these are the places each one hides the settings that stop
 * Kindesk in the background. Every page is tried in order, then the app's own page as a safe fallback.
 */
final class PhoneCheck {

    private PhoneCheck() {
    }

    static String brand() {
        String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.ROOT);
        String b = Build.BRAND == null ? "" : Build.BRAND.toLowerCase(Locale.ROOT);
        String s = m + " " + b;
        if (s.contains("xiaomi") || s.contains("redmi") || s.contains("poco")) return "xiaomi";
        if (s.contains("realme")) return "realme";
        if (s.contains("oneplus")) return "oneplus";
        if (s.contains("oppo")) return "oppo";
        if (s.contains("vivo") || s.contains("iqoo")) return "vivo";
        if (s.contains("samsung")) return "samsung";
        if (s.contains("honor")) return "honor";
        if (s.contains("huawei")) return "huawei";
        if (s.contains("motorola") || s.contains("moto")) return "motorola";
        if (s.contains("nokia") || s.contains("hmd")) return "nokia";
        if (s.contains("tecno") || s.contains("infinix") || s.contains("itel")) return "transsion";
        if (s.contains("asus")) return "asus";
        if (s.contains("lava") || s.contains("micromax")) return "lava";
        if (s.contains("google")) return "google";
        return "other";
    }

    /** Brands known to stop apps in the background unless Auto-start / background activity is allowed. */
    static boolean strictBrand() {
        switch (brand()) {
            case "xiaomi":
            case "realme":
            case "oneplus":
            case "oppo":
            case "vivo":
            case "honor":
            case "huawei":
            case "transsion":
            case "asus":
            case "samsung":
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ the checks

    static boolean remoteHelpOn(Context c) {
        return RemoteControlService.isOn(c);
    }

    /** Switched on in Settings but stopped by the phone: needs OFF then ON again. */
    static boolean remoteHelpStopped(Context c) {
        return RemoteControlService.isOn(c) && RemoteControlService.instance == null;
    }

    static boolean batteryFree(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isIgnoringBatteryOptimizations(c.getPackageName());
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Data saver blocks Kindesk's internet in the background (help stops when the person switches apps). */
    static boolean backgroundDataOk(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            return cm == null || cm.getRestrictBackgroundStatus() != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Auto-start can't be read by apps: we remember that the person checked it. */
    static boolean autoStartChecked(Context c) {
        return !strictBrand() || c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).getBoolean("autostart_checked", false);
    }

    static void markAutoStartChecked(Context c) {
        c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit().putBoolean("autostart_checked", true).apply();
    }

    /** How many things may stop remote help on this phone. */
    static int problems(Context c) {
        int n = 0;
        if (!remoteHelpOn(c) || remoteHelpStopped(c)) n++;
        if (!batteryFree(c)) n++;
        if (!backgroundDataOk(c)) n++;
        if (!autoStartChecked(c)) n++;
        return n;
    }

    /** For problem reports: a short code of what is not ready. */
    static String summary(Context c) {
        StringBuilder b = new StringBuilder();
        if (!remoteHelpOn(c)) b.append("off;");
        else if (remoteHelpStopped(c)) b.append("stopped;");
        if (!batteryFree(c)) b.append("battery;");
        if (!backgroundDataOk(c)) b.append("data;");
        if (!autoStartChecked(c)) b.append("autostart;");
        return b.toString();
    }

    // ------------------------------------------------------------------ brand pages

    private static final String[][] AUTOSTART = {
            // Xiaomi, Redmi, Poco
            {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
            // Oppo, Realme, OnePlus (ColorOS)
            {"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
            {"com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"},
            {"com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"},
            {"com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"},
            {"com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"},
            // Vivo, iQOO
            {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
            {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"},
            {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"},
            // Huawei, Honor
            {"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
            {"com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"},
            {"com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
            // Tecno, Infinix, itel
            {"com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"},
            // Asus
            {"com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"},
            // Samsung: "Never sleeping apps"
            {"com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"},
            {"com.samsung.android.sm", "com.samsung.android.sm.battery.ui.BatteryActivity"},
            // Nokia (HMD)
            {"com.evenwell.powersaving.g3", "com.evenwell.powersaving.g3.exception.PowerSaverExceptionActivity"},
    };

    /** Opens the brand's Auto-start / background launch page, or the app's own page. */
    static void openAutoStart(Context c) {
        for (String[] a : AUTOSTART) {
            Intent i = new Intent().setComponent(new ComponentName(a[0], a[1])).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (tryStart(c, i)) return;
        }
        openAppPage(c);
    }

    /** Opens the page where battery limits for Kindesk can be removed. */
    static void openBattery(Context c) {
        String b = brand();
        if (b.equals("xiaomi")) {
            Intent i = new Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY")
                    .setComponent(new ComponentName("com.miui.powerkeeper",
                            "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
                    .putExtra("package_name", c.getPackageName()).putExtra("package_label", "Kindesk")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (tryStart(c, i)) return;
        }
        // Every other phone: the app's own page has Battery → Unrestricted / Allow background activity.
        openAppPage(c);
    }

    static void openBatteryList(Context c) {
        if (!tryStart(c, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) openAppPage(c);
    }

    static void openBackgroundData(Context c) {
        if (!tryStart(c, new Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,
                Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) openAppPage(c);
    }

    // ------------------------------------------------------------------ Google Play: prominent disclosure

    static boolean accessibilityConsent(Context c) {
        return c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).getBoolean("a11y_consent", false);
    }

    /**
     * Google Play requires this in-app explanation, and the person's "I agree", before anyone is sent to the
     * Accessibility setting. Shown every time from here; the Settings page opens only after Agree.
     */
    static void disclosureThenOpen(Activity a) {
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("Kindesk uses the Accessibility service"))
                .setMessage(Lang.t("Kindesk uses Android's Accessibility Service API for one thing only: remote help, so a person you choose can help you use this phone.\n\nWHAT IT DOES\n• Performs the taps, swipes and typing of the helper you allowed.\n• Reads what kind of screen is open, only to find banking, UPI, payment and password screens and hide them from the helper.\n• Shows the red Stop bar over other apps.\n\nWHAT IT DOES NOT DO\n• It does not collect, save or send your screen content, messages or typing to Kindesk or anyone else.\n• It never works by itself: only while you share your screen and after you tap Allow. Never types into password boxes.\n\nYou can switch it off any time in Settings → Accessibility. Tap I agree to open that page."))
                .setNegativeButton(Lang.t("No thanks"), null)
                .setPositiveButton(Lang.t("I agree"), (d, w) -> {
                    a.getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit().putBoolean("a11y_consent", true)
                            .apply();
                    openAccessibilityNow(a);
                })
                .show();
    }

    static void openAccessibility(Context c) {
        if (c instanceof Activity && !accessibilityConsent(c)) {
            disclosureThenOpen((Activity) c);
            return;
        }
        openAccessibilityNow(c);
    }

    private static void openAccessibilityNow(Context c) {
        if (!tryStart(c, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            openAppPage(c);
        }
    }

    static void openAppPage(Context c) {
        tryStart(c, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.getPackageName()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static boolean tryStart(Context c, Intent i) {
        try {
            // No resolveActivity check: Android 11+ hides other apps' pages from it, so just try to open each one.
            c.startActivity(i);
            return true;
        } catch (RuntimeException e) { // SecurityException on some phones: try the next page
            return false;
        }
    }

    // ------------------------------------------------------------------ plain steps per brand

    static String batterySteps() {
        switch (brand()) {
            case "xiaomi":
                return "Battery saver \u2192 No restrictions.";
            case "oppo":
            case "realme":
            case "oneplus":
                return "Battery \u2192 Allow background activity (and Allow foreground activity) \u2192 On.";
            case "vivo":
                return "Battery \u2192 Allow high background power consumption \u2192 On.";
            case "samsung":
                return "Battery \u2192 Unrestricted.";
            case "huawei":
            case "honor":
                return "Battery \u2192 App launch \u2192 Manage manually \u2192 all On.";
            case "transsion":
                return "Battery \u2192 No restrictions, and remove Kindesk from Phone Master's power saving.";
            default:
                return "Battery \u2192 Unrestricted (or Don't optimise).";
        }
    }

    static String autoStartSteps() {
        switch (brand()) {
            case "xiaomi":
                return "Find Kindesk and switch Autostart on.";
            case "oppo":
            case "realme":
            case "oneplus":
                return "Find Kindesk and switch Auto launch (or Allow auto-start) on.";
            case "vivo":
                return "Find Kindesk and allow Background start / Auto-start.";
            case "samsung":
                return "Never sleeping apps \u2192 + \u2192 add Kindesk.";
            case "huawei":
            case "honor":
                return "Find Kindesk \u2192 Manage manually \u2192 Auto-launch, Secondary launch and Run in background on.";
            case "transsion":
                return "Find Kindesk and switch Auto-start on.";
            default:
                return "If your phone has Auto-start, switch it on for Kindesk.";
        }
    }

    static String brandName() {
        switch (brand()) {
            case "xiaomi":
                return "Xiaomi / Redmi / Poco";
            case "oppo":
                return "Oppo";
            case "realme":
                return "Realme";
            case "oneplus":
                return "OnePlus";
            case "vivo":
                return "Vivo / iQOO";
            case "samsung":
                return "Samsung";
            case "huawei":
                return "Huawei";
            case "honor":
                return "Honor";
            case "transsion":
                return "Tecno / Infinix / itel";
            default:
                return Build.MANUFACTURER == null ? "your phone" : Build.MANUFACTURER;
        }
    }
}
