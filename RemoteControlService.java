package app.kindesk;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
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
                    break;
                case Room.IN_MOVE:
                    if (stroke != null && Math.hypot(x - lastX, y - lastY) > 2) {
                        stroke.lineTo(x, y);
                        lastX = x;
                        lastY = y;
                    }
                    break;
                case Room.IN_UP:
                    if (stroke != null) {
                        stroke.lineTo(x, y);
                        long took = System.currentTimeMillis() - strokeStart;
                        boolean still = Math.hypot(x - firstX, y - firstY) < 12;
                        // A tap is short; holding still is a long press; anything else is a swipe or drag.
                        long duration = still ? (took > 450 ? 700 : 60) : Math.max(80, Math.min(took, 1500));
                        play(stroke, duration);
                        stroke = null;
                    }
                    break;
                case Room.IN_CLICK: {
                    Path p = new Path();
                    p.moveTo(x, y);
                    play(p, 60);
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
