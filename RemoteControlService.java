package app.kindesk;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import java.util.List;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Lets a helper tap, swipe and type on this phone — only after the owner tapped Allow for that person.
 *
 * Android allows this only through an Accessibility service that the owner switches on in Settings.
 * Safety built in:
 * - Input is accepted only from the one person the owner allowed (checked in MeetingSession).
 * - A red bar "<name> is controlling your phone — Stop" stays on top of every app while control lasts.
 * - On banking, UPI and payment apps, and on any screen with a password or PIN box, control pauses and
 *   the shared picture is hidden, so a helper (or a scammer) cannot see or touch money or OTPs.
 */
public class RemoteControlService extends AccessibilityService {

    static volatile RemoteControlService instance;
    /** True while a banking/payment app or a password box is on screen. */
    static volatile boolean privateScreen;

    /** Package names (or their start) of banking, UPI and payment apps. Control pauses inside them. */
    static final String[] PRIVATE_APPS = {
        "com.phonepe", "net.one97.paytm", "com.google.android.apps.nbu.paisa", "in.org.npci.upiapp",
        "in.amazon.mShop.android.shopping.upi", "com.mobikwik", "com.freecharge", "com.sbi", "com.csam.icici",
        "com.snapwork.hdfc", "com.hdfcbank", "com.axis.mobile", "com.msf.kbank", "com.kotak", "com.bankofbaroda",
        "com.pnb", "com.canarabank", "com.unionbank", "com.infrasoft.uboi", "com.idbibank", "com.yesbank",
        "com.indusind", "com.fedbank", "com.rblbank", "com.dbs", "com.whatsapp.payments", "com.cred",
        "com.dreamplug", "com.zerodha", "com.upstox", "com.groww", "com.angelbroking", "com.paypal",
        "com.google.android.apps.walletnfcrel", "com.samsung.android.spay", "com.truecaller.pay", "money.jupiter",
        "com.fi.money", "com.slice", "com.navi", "com.bharatpe", "com.lic", "com.icicipru",
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private View bar;
    private TextView barText;
    private String controllerName;

    // The stroke being drawn by the helper (from IN_DOWN to IN_UP).
    private Path stroke;
    private long strokeStart;
    private float lastX;
    private float lastY;
    private float firstX;
    private float firstY;

    /** Whether the owner has switched Kindesk on under Settings → Accessibility. */
    static boolean isOn(Context c) {
        String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return list != null && list.contains(c.getPackageName() + "/");
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
        Lang.init(this);
        // Switched back on in the middle of being helped: show the red Stop bar again.
        MeetingSession s = MeetingSession.current;
        if (s != null && s.controlledBy >= 0 && s.controlledByName != null) main.post(() -> showBar(s.controlledByName));
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        hideBar();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        // Nothing to stop.
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        int type = event.getEventType();
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && type != AccessibilityEvent.TYPE_VIEW_FOCUSED) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null || pkg.toString().equals(getPackageName())) return;
        boolean secret = isPrivateApp(pkg.toString()) || hasPasswordBox();
        if (secret != privateScreen) {
            privateScreen = secret;
            main.post(this::updateBar);
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            MeetingSession s = MeetingSession.current;
            if (s != null && s.fleetGap > 0) {
                if (secret) s.reportFleetState("Private screen", "", "");
                else s.reportFleetState(appName(pkg.toString()), joined(event.getText()), "");
            }
        }
    }

    static boolean isPrivateApp(String pkg) {
        for (String p : PRIVATE_APPS) {
            if (pkg.startsWith(p)) return true;
        }
        return false;
    }

    private boolean hasPasswordBox() {
        AccessibilityNodeInfo root;
        try {
            root = getRootInActiveWindow();
        } catch (RuntimeException e) {
            return false;
        }
        if (root == null) return false;
        return findPassword(root, 0, new int[]{0});
    }

    private static boolean findPassword(AccessibilityNodeInfo n, int depth, int[] seen) {
        if (n == null || depth > 25 || seen[0]++ > 400) return false;
        if (n.isPassword()) return true;
        for (int i = 0; i < n.getChildCount(); i++) {
            if (findPassword(n.getChild(i), depth + 1, seen)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ the red bar

    private PointerView markView;

    /** The helper's lines and "tap here" rings, on top of every app. Never touchable: taps go to the app below. */
    void showMarks() {
        main.post(() -> {
            MeetingSession s = MeetingSession.current;
            if (s == null) return;
            if (markView == null) {
                PointerView v = new PointerView(this, null, s.myId, 5000);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
                try {
                    ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(v, lp);
                    markView = v;
                } catch (RuntimeException e) {
                    return;
                }
            }
            markView.invalidate();
        });
    }

    void hideMarks() {
        main.post(() -> {
            if (markView != null) {
                try {
                    ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(markView);
                } catch (RuntimeException ignored) {
                    // Already gone.
                }
            }
            markView = null;
        });
    }

    /** Shows "<name> is controlling your phone — Stop" on top of every app. */
    void showBar(String name) {
        main.post(() -> {
            controllerName = name;
            if (bar == null) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundColor(0xFFD93A3A);
                int p = Ui.dp(this, 8);
                row.setPadding(p * 2, p, p, p);
                barText = new TextView(this);
                barText.setTextColor(0xFFFFFFFF);
                barText.setTextSize(14);
                row.addView(barText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                Button stop = new Button(this);
                stop.setText(Lang.t("Stop"));
                stop.setOnClickListener(v -> {
                    MeetingSession s = MeetingSession.current;
                    if (s != null) s.ownerStoppedControl();
                });
                row.addView(stop);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP;
                try {
                    ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(row, lp);
                    bar = row;
                } catch (RuntimeException e) {
                    bar = null;
                }
            }
            updateBar();
        });
    }

    private void updateBar() {
        if (barText == null || controllerName == null) return;
        barText.setText(privateScreen
                ? Lang.t("Private screen: {name} cannot see or touch it now", controllerName)
                : Lang.t("{name} is controlling your phone", controllerName));
    }

    void hideBar() {
        main.post(() -> {
            controllerName = null;
            if (bar != null) {
                try {
                    ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(bar);
                } catch (RuntimeException ignored) {
                    // Already gone.
                }
            }
            bar = null;
            barText = null;
            stroke = null;
        });
    }

    // ------------------------------------------------------------------ doing what the helper asks

    /** One input from the allowed helper. x and y are 0..1 across the shared screen. */
    void input(Room.Input in) {
        main.post(() -> {
            if (privateScreen) return; // never touch banking, payment or password screens
            DisplayMetrics m = new DisplayMetrics();
            ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
            float x = in.x * m.widthPixels;
            float y = in.y * m.heightPixels;
            switch (in.action) {
                case Room.IN_DOWN:
                    stroke = new Path();
                    stroke.moveTo(x, y);
                    strokeStart = System.currentTimeMillis();
                    firstX = lastX = x;
                    firstY = lastY = y;
                    liveReset();
                    break;
                case Room.IN_MOVE:
                    if (stroke != null && Math.hypot(x - lastX, y - lastY) > 2) {
                        stroke.lineTo(x, y);
                        lastX = x;
                        lastY = y;
                        liveMove(x, y);
                    }
                    break;
                case Room.IN_UP:
                    if (stroke != null && liveUp(x, y)) {
                        stroke = null; // the finger moved live on the phone: already done
                        break;
                    }
                    if (stroke != null) {
                        stroke.lineTo(x, y);
                        long took = System.currentTimeMillis() - strokeStart;
                        boolean still = Math.hypot(x - firstX, y - firstY) < 12;
                        MeetingSession fs = MeetingSession.current;
                        if (still && in.code == 1 && fs != null && fs.fleetGap > 0) {
                            // Kindesk Fleet, smart mode: say which button this was, so the controller can press
                            // the button with the same name on phones of other models.
                            fs.reportFleetState("", "", "tap:" + labelAt((int) firstX, (int) firstY));
                        }
                        // A tap is short; holding still is a long press; anything else is a swipe or drag.
                        if (still && took <= 450) {
                            tap(firstX, firstY); // a tap: with a fallback for phones that drop short gestures
                        } else {
                            long duration = still ? 700 : Math.max(80, Math.min(took, 1500));
                            play(stroke, duration);
                        }
                        stroke = null;
                    }
                    break;
                case Room.IN_CLICK: {
                    tap(x, y);
                    break;
                }
                case Room.IN_WHEEL: {
                    // Mouse wheel from a computer: scroll the page.
                    float cx = m.widthPixels / 2f;
                    float from = m.heightPixels * 0.5f;
                    float to = from - Math.signum(in.code) * m.heightPixels * 0.25f;
                    Path p = new Path();
                    p.moveTo(cx, from);
                    p.lineTo(cx, to);
                    play(p, 250);
                    break;
                }
                case Room.IN_GLOBAL:
                    global(in.code);
                    break;
                case Room.IN_CHAR:
                    type(in.code);
                    break;
                case Room.IN_KEY_DOWN:
                    key(in.code);
                    break;
                default:
                    break;
            }
        });
    }

    // ------------------------------------------------------------------ Kindesk Fleet, smart mode

    /** Runs one smart command from the controller: click a button by name, scroll, open a link or app, type. */
    void fleetCommand(String op, String arg) {
        main.post(() -> {
            MeetingSession s = MeetingSession.current;
            if ("doctor".equals(op)) {
                if (s != null) s.reportDoctor(healthReport());
                return;
            }
            if (privateScreen) {
                if (s != null) s.reportFleetState("Private screen", "", "miss:" + arg);
                return;
            }
            boolean ok = true;
            if (op.startsWith("settings:")) {
                ok = openSettings(op.substring(9));
                if (s != null) s.reportFleetState("", "", (ok ? "done:" : "miss:") + op);
                return;
            }
            switch (op) {
                case "volup":
                    ok = soundUp();
                    break;
                case "click": {
                    AccessibilityNodeInfo n = findByLabel(arg);
                    while (n != null && !n.isClickable()) n = n.getParent();
                    ok = n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    break;
                }
                case "scroll": {
                    AccessibilityNodeInfo n = biggestScrollable();
                    ok = n != null && n.performAction("down".equals(arg)
                            ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                    break;
                }
                case "url":
                    ok = open(new Intent(Intent.ACTION_VIEW, Uri.parse(arg)));
                    break;
                case "app": {
                    Intent launch = null;
                    try {
                        launch = getPackageManager().getLaunchIntentForPackage(arg);
                    } catch (RuntimeException ignored) {
                        // Not visible to us: use the Play Store page instead.
                    }
                    ok = open(launch != null ? launch
                            : new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + arg)));
                    break;
                }
                case "type":
                    arg.codePoints().limit(300).forEach(this::type);
                    break;
                case "enter":
                    type(10);
                    break;
                case "home":
                    global(Room.GLOBAL_HOME);
                    break;
                case "back":
                    global(Room.GLOBAL_BACK);
                    break;
                default:
                    ok = false;
                    break;
            }
            if (s != null) s.reportFleetState("", "", (ok ? "done:" : "miss:") + arg);
        });
    }

    // ------------------------------------------------------------------ Phone Doctor

    /** A short health report: battery, storage, network, airplane mode and sound. Nothing personal. */
    private String healthReport() {
        StringBuilder b = new StringBuilder();
        try {
            Intent bi = registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int level = bi.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
                int scale = bi.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
                int status = bi.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1);
                boolean charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING
                        || status == android.os.BatteryManager.BATTERY_STATUS_FULL;
                b.append("b=").append(level * 100 / Math.max(1, scale)).append(";c=").append(charging ? 1 : 0).append(';');
            }
        } catch (RuntimeException ignored) {
            // No battery reading.
        }
        try {
            android.os.StatFs fs = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
            b.append("sf=").append(fs.getAvailableBytes() / 1_000_000L).append(";st=").append(fs.getTotalBytes() / 1_000_000L)
                    .append(';');
        } catch (RuntimeException ignored) {
            // No storage reading.
        }
        String net = "none";
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities nc = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc != null) {
                if (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) net = "wifi";
                else if (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) net = "mobile";
                else net = "other";
            }
        } catch (RuntimeException ignored) {
            net = "?";
        }
        b.append("net=").append(net).append(';');
        try {
            int air = Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0);
            b.append("air=").append(air).append(';');
        } catch (RuntimeException ignored) {
            // Unknown.
        }
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) {
                int mode = am.getRingerMode();
                b.append("ring=").append(mode == android.media.AudioManager.RINGER_MODE_SILENT ? "silent"
                        : mode == android.media.AudioManager.RINGER_MODE_VIBRATE ? "vibrate" : "normal").append(';');
                int max = Math.max(1, am.getStreamMaxVolume(android.media.AudioManager.STREAM_RING));
                b.append("vol=").append(am.getStreamVolume(android.media.AudioManager.STREAM_RING) * 100 / max).append(';');
            }
        } catch (RuntimeException ignored) {
            // Unknown.
        }
        return b.toString();
    }

    private boolean soundUp() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return false;
            try {
                if (am.getRingerMode() != android.media.AudioManager.RINGER_MODE_NORMAL) {
                    am.setRingerMode(android.media.AudioManager.RINGER_MODE_NORMAL);
                }
            } catch (SecurityException e) {
                // Do Not Disturb blocks this; the volume keys below still work.
            }
            for (int st : new int[] {android.media.AudioManager.STREAM_RING, android.media.AudioManager.STREAM_MUSIC}) {
                int max = am.getStreamMaxVolume(st);
                am.setStreamVolume(st, Math.max(am.getStreamVolume(st), max * 3 / 4), android.media.AudioManager.FLAG_SHOW_UI);
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Opens the right Settings page on the helped phone for the helper to finish the fix. */
    private boolean openSettings(String which) {
        boolean q = android.os.Build.VERSION.SDK_INT >= 29;
        String action;
        switch (which) {
            case "battery":
                action = Settings.ACTION_BATTERY_SAVER_SETTINGS;
                break;
            case "storage":
                action = Settings.ACTION_INTERNAL_STORAGE_SETTINGS;
                break;
            case "wifi":
                action = q ? "android.settings.panel.action.WIFI" : Settings.ACTION_WIFI_SETTINGS;
                break;
            case "data":
                action = q ? "android.settings.panel.action.INTERNET_CONNECTIVITY" : Settings.ACTION_WIRELESS_SETTINGS;
                break;
            case "airplane":
                action = Settings.ACTION_AIRPLANE_MODE_SETTINGS;
                break;
            default:
                action = q ? "android.settings.panel.action.VOLUME" : Settings.ACTION_SOUND_SETTINGS;
                break;
        }
        return open(new Intent(action));
    }

    private boolean open(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The name of the button or text under a point on the screen (what a person would call it). */
    private String labelAt(int x, int y) {
        AccessibilityNodeInfo root;
        try {
            root = getRootInActiveWindow();
        } catch (RuntimeException e) {
            return "";
        }
        AccessibilityNodeInfo hit = deepestAt(root, x, y, 0);
        for (AccessibilityNodeInfo n = hit; n != null; n = n.getParent()) {
            String own = label(n);
            if (!own.isEmpty()) return own;
            if (n.isClickable()) {
                String inside = firstText(n, 0);
                if (!inside.isEmpty()) return inside;
            }
        }
        return "";
    }

    private static AccessibilityNodeInfo deepestAt(AccessibilityNodeInfo n, int x, int y, int depth) {
        if (n == null || depth > 30) return null;
        android.graphics.Rect r = new android.graphics.Rect();
        n.getBoundsInScreen(r);
        if (!r.contains(x, y) || !n.isVisibleToUser()) return null;
        for (int i = n.getChildCount() - 1; i >= 0; i--) {
            AccessibilityNodeInfo hit = deepestAt(n.getChild(i), x, y, depth + 1);
            if (hit != null) return hit;
        }
        return n;
    }

    private static String label(AccessibilityNodeInfo n) {
        if (n == null || n.isPassword()) return "";
        CharSequence t = n.getText();
        if (t == null || t.toString().trim().isEmpty()) t = n.getContentDescription();
        if (t == null) return "";
        String s = t.toString().trim();
        return s.length() > 60 ? "" : s; // long text is content, not a button name
    }

    private static String firstText(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 6) return "";
        String own = label(n);
        if (!own.isEmpty()) return own;
        for (int i = 0; i < n.getChildCount(); i++) {
            String t = firstText(n.getChild(i), depth + 1);
            if (!t.isEmpty()) return t;
        }
        return "";
    }

    /** Finds a visible button or text by its name: exact first (any case), else one that contains it. */
    private AccessibilityNodeInfo findByLabel(String want) {
        if (want == null || want.trim().isEmpty()) return null;
        String w = want.trim().toLowerCase(java.util.Locale.ROOT);
        AccessibilityNodeInfo root;
        try {
            root = getRootInActiveWindow();
        } catch (RuntimeException e) {
            return null;
        }
        if (root == null) return null;
        AccessibilityNodeInfo partial = null;
        java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 800) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null) continue;
            String l = label(n).toLowerCase(java.util.Locale.ROOT);
            if (!l.isEmpty() && n.isVisibleToUser()) {
                if (l.equals(w)) return n;
                if (partial == null && l.contains(w)) partial = n;
            }
            for (int i = 0; i < n.getChildCount(); i++) q.add(n.getChild(i));
        }
        return partial;
    }

    private AccessibilityNodeInfo biggestScrollable() {
        AccessibilityNodeInfo root;
        try {
            root = getRootInActiveWindow();
        } catch (RuntimeException e) {
            return null;
        }
        AccessibilityNodeInfo best = null;
        long bestArea = 0;
        java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
        if (root != null) q.add(root);
        int seen = 0;
        android.graphics.Rect r = new android.graphics.Rect();
        while (!q.isEmpty() && seen++ < 800) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null) continue;
            if (n.isScrollable() && n.isVisibleToUser()) {
                n.getBoundsInScreen(r);
                long area = (long) r.width() * r.height();
                if (area > bestArea) {
                    bestArea = area;
                    best = n;
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) q.add(n.getChild(i));
        }
        return best;
    }

    private String appName(String pkg) {
        try {
            return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            int dot = pkg.lastIndexOf('.');
            return dot >= 0 ? pkg.substring(dot + 1) : pkg;
        }
    }

    private static String joined(List<CharSequence> parts) {
        if (parts == null || parts.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (CharSequence c : parts) {
            if (c == null) continue;
            if (b.length() > 0) b.append(' ');
            b.append(c);
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ live drag and scroll
    /*
     * A drag or scroll moves on this phone while the helper's finger moves (Android 8+ "continued strokes"),
     * instead of being played back only after the finger lifts. A tap or long press stays as before.
     * If this phone cancels a continued stroke (some brands do), it falls back to playing the swipe at the end.
     */
    private static volatile boolean liveBroken;
    private GestureDescription.StrokeDescription liveStroke;
    private boolean liveOn;
    private boolean liveInFlight;
    private boolean liveEnding;
    private boolean liveFailed;
    private float liveX;
    private float liveY;
    private long liveAt;
    private final List<float[]> livePending = new java.util.ArrayList<>();

    private void liveReset() {
        liveStroke = null;
        liveOn = false;
        liveInFlight = false;
        liveEnding = false;
        liveFailed = false;
        livePending.clear();
    }

    private void liveMove(float x, float y) {
        if (liveBroken || liveFailed) return;
        if (!liveOn) {
            if (Math.hypot(x - firstX, y - firstY) < 18) return; // still a tap or long press so far
            liveOn = true;
            liveX = firstX;
            liveY = firstY;
            liveAt = strokeStart;
        }
        livePending.add(new float[] {x, y});
        if (!liveInFlight) liveSend(false);
    }

    /** Finger lifted: true if the gesture was live (and is now finished). */
    private boolean liveUp(float x, float y) {
        if (!liveOn || liveFailed) return false;
        livePending.add(new float[] {x, y});
        liveEnding = true;
        if (!liveInFlight) liveSend(true);
        return true;
    }

    private void liveSend(boolean last) {
        if (livePending.isEmpty() && !last) return;
        Path seg = new Path();
        seg.moveTo(liveX, liveY);
        for (float[] pt : livePending) seg.lineTo(pt[0], pt[1]);
        if (livePending.isEmpty()) seg.lineTo(liveX + 0.5f, liveY + 0.5f); // a path needs some length
        float[] end = livePending.isEmpty() ? new float[] {liveX, liveY} : livePending.get(livePending.size() - 1);
        livePending.clear();
        long now = System.currentTimeMillis();
        long dur = Math.max(16, Math.min(now - liveAt, 300));
        boolean more = !last;
        try {
            liveStroke = liveStroke == null
                    ? new GestureDescription.StrokeDescription(seg, 0, dur, more)
                    : liveStroke.continueStroke(seg, 0, dur, more);
            GestureDescription g = new GestureDescription.Builder().addStroke(liveStroke).build();
            liveInFlight = true;
            liveX = end[0];
            liveY = end[1];
            liveAt = now;
            boolean sent = dispatchGesture(g, new GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription d) {
                    liveInFlight = false;
                    if (!more) {
                        liveStroke = null;
                        return;
                    }
                    if (liveEnding) liveSend(true);
                    else if (!livePending.isEmpty()) liveSend(false);
                }

                @Override
                public void onCancelled(GestureDescription d) {
                    liveInFlight = false;
                    liveFail();
                }
            }, main);
            if (!sent) liveFail();
        } catch (RuntimeException e) {
            liveInFlight = false;
            liveFail();
        }
    }

    private void liveFail() {
        if (!liveFailed) Usage.count(this, "c_gcancel");
        // Fall back for the rest of this session: the swipe is played when the finger lifts, as before.
        liveBroken = true;
        liveFailed = true;
        liveStroke = null;
        livePending.clear();
        if (liveEnding && stroke != null) {
            long took = System.currentTimeMillis() - strokeStart;
            play(stroke, Math.max(80, Math.min(took, 1500)));
            stroke = null;
        }
    }

    /**
     * A tap. 100 ms (some Vivo and Oppo phones ignore shorter taps). If this phone refuses or cancels the gesture,
     * press the button under that point directly instead.
     */
    private void tap(float x, float y) {
        Path p = new Path();
        p.moveTo(x, y);
        try {
            GestureDescription g = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0, 100)).build();
            boolean sent = dispatchGesture(g, new GestureResultCallback() {
                @Override
                public void onCancelled(GestureDescription d) {
                    clickAt(x, y);
                }
            }, main);
            if (!sent) clickAt(x, y);
        } catch (RuntimeException e) {
            clickAt(x, y);
        }
    }

    /** Presses the smallest clickable thing under (x, y), the way a screen reader would. */
    private void clickAt(float x, float y) {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            AccessibilityNodeInfo hit = root == null ? null : deepestClickable(root, (int) x, (int) y, 0);
            if (hit != null && hit.performAction(AccessibilityNodeInfo.ACTION_CLICK)) Usage.count(this, "c_tapfix");
        } catch (RuntimeException ignored) {
            // Nothing to press there.
        }
    }

    private static AccessibilityNodeInfo deepestClickable(AccessibilityNodeInfo n, int x, int y, int depth) {
        if (n == null || depth > 30) return null;
        android.graphics.Rect r = new android.graphics.Rect();
        n.getBoundsInScreen(r);
        if (!r.contains(x, y)) return null;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = deepestClickable(n.getChild(i), x, y, depth + 1);
            if (c != null) return c;
        }
        return n.isClickable() && n.isEnabled() ? n : null;
    }

    private void play(Path path, long duration) {
        try {
            GestureDescription g = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0, duration))
                    .build();
            dispatchGesture(g, null, null);
        } catch (RuntimeException ignored) {
            // A gesture outside the screen: skip it.
        }
    }

    private void global(int code) {
        switch (code) {
            case Room.GLOBAL_BACK:
                performGlobalAction(GLOBAL_ACTION_BACK);
                break;
            case Room.GLOBAL_HOME:
                performGlobalAction(GLOBAL_ACTION_HOME);
                break;
            case Room.GLOBAL_RECENTS:
                performGlobalAction(GLOBAL_ACTION_RECENTS);
                break;
            case Room.GLOBAL_NOTIFICATIONS:
                performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
                break;
            default:
                break;
        }
    }

    /** Keys from a computer keyboard (Java key codes). */
    private void key(int code) {
        if (code == 8) type(8);              // Backspace
        else if (code == 10) type(10);       // Enter
        else if (code == 27) global(Room.GLOBAL_BACK);   // Escape
        else if (code == 36) global(Room.GLOBAL_HOME);   // Home
    }

    /** Types into whichever text box has focus. 8 deletes one character; 10 is Enter. */
    private void type(int ch) {
        AccessibilityNodeInfo box;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            box = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        } catch (RuntimeException e) {
            return;
        }
        if (box == null || !box.isEditable() || box.isPassword()) return; // never type into password boxes
        if (ch == 10) {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                box.performAction(android.R.id.accessibilityActionImeEnter);
            }
            return;
        }
        CharSequence now = box.getText();
        String text = now == null || box.isShowingHintText() ? "" : now.toString();
        if (ch == 8) {
            if (text.isEmpty()) return;
            text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
        } else if (ch >= 32) {
            text = text + new String(Character.toChars(ch));
        } else {
            return;
        }
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }
}
