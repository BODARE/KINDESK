package app.kindesk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Kindesk's main screens (design E, "Family Circle"):
 * a welcome with sign in / create account / skip, then Home (your circle first), Circle and Profile.
 */
public class MainActivity extends Activity {

    private static final int WHITE = 0xFFFFFFFF;
    private static final int RED = 0xFFD93A3F;
    private static final int LINE = 0xFFE4E1F2;
    private static final int PALE = 0xFFE2D6FB;
    private static final int HINT = 0xFF9C98B5;

    private FrameLayout frame;
    private static final int REQ_PHOTO = 41;
    private static final int REQ_UNLOCK = 42;
    private static final int REQ_LOCK_ON = 43;
    private static final int REQ_OUTSIDE_ON = 45;
    /** Kindesk was unlocked with the phone's screen lock in this run of the app. */
    private static boolean unlocked;
    private boolean signUpMode;
    private boolean busy;
    private String selectedCode; // the circle person shown in the card on Home

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Lang.init(this);
        frame = new FrameLayout(this);
        frame.setBackgroundColor(Ui.PAPER);
        setContentView(frame);
        if (Profile.appLock(this) && !unlocked && Profile.phoneHasLock(this)) {
            askUnlock();
            return;
        }
        unlocked = true;
        if (needsWelcome()) showAuth();
        else showHome();
        ReminderReceiver.schedule(this);
        Updater.checkSoon(this, false); // offers the newest version, if there is one
    }

    @Override
    protected void onResume() {
        super.onResume();
        RelayLink.warmUp(server());
        Plans.refresh(this, server(), null);
        // Scam Radar: pick up any alerts from the family now, and keep checking every 15 minutes.
        ScamRadar.schedule(this);
        String srv = server();
        new Thread(() -> ScamRadar.check(getApplicationContext(), srv), "kindesk-scam-check").start();
        if (!unlocked || busy || frame.getTag() == null) return;
        if (needsWelcome()) {
            if (!"auth".equals(frame.getTag())) showAuth();
        } else if ("home".equals(frame.getTag())) {
            showHome();
        } else if ("profile".equals(frame.getTag())) {
            showProfile();
        } else if ("ready".equals(frame.getTag())) {
            showReady();
        } else if ("tools".equals(frame.getTag())) {
            showTools();
        } else if ("plans".equals(frame.getTag())) {
            showPlans();
        }
    }

    @Override
    public void onBackPressed() {
        Object tag = frame.getTag();
        if ("ready".equals(tag)) {
            readyDone();
            return;
        }
        if ("plans".equals(tag)) {
            showTools();
            return;
        }
        if ("circle".equals(tag) || "profile".equals(tag) || "tools".equals(tag)) {
            showHome();
            return;
        }
        super.onBackPressed();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("kindesk", MODE_PRIVATE);
    }

    private boolean needsWelcome() {
        return Account.load(getFilesDir()) == null && !prefs().getBoolean("guest", false);
    }

    private String server() {
        String s = prefs().getString("server", "");
        return s == null || s.trim().isEmpty() ? Room.DEFAULT_SERVER : s;
    }

    private String savedName() {
        String n = prefs().getString("name", "");
        return n == null ? "" : n.trim();
    }

    // =================================================================== welcome: sign in / create account

    private void showAuth() {
        frame.setTag("auth");
        frame.removeAllViews();
        Ui.fitSystemBars(this, Ui.VIOLET);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.PAPER);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // Purple header with the family-circle picture
        FrameLayout hero = new FrameLayout(this);
        hero.setBackground(bottomRounded(Ui.VIOLET, 40));
        hero.addView(new OrbitView(this, orbitNames()), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(300)));
        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout logoBox = new FrameLayout(this);
        logoBox.setBackground(round(WHITE, 10));
        logoBox.setPadding(dp(3), dp(3), dp(3), dp(3));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_kindesk_full);
        logoBox.addView(logo, new FrameLayout.LayoutParams(dp(26), dp(26)));
        brand.addView(logoBox);
        TextView bn = Ui.text(this, "Kindesk", 18, WHITE, true);
        bn.setPadding(dp(8), 0, 0, 0);
        brand.addView(bn);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        bl.setMargins(dp(20), dp(16), 0, 0);
        hero.addView(brand, bl);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        ll.setMargins(0, dp(14), dp(16), 0);
        hero.addView(languageChip(), ll);
        page.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), dp(22), dp(24), dp(20));
        page.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (signUpMode) {
            body.addView(Ui.text(this, Lang.t("Create your free account"), 24, Ui.INK, true));
            body.addView(Ui.text(this, Lang.t("Keeps your circle and meetings the same on your phone and computer."),
                    14, Ui.MUTED, false), Ui.wide(this, 6));
        } else {
            TextView h = Ui.text(this, Lang.t("Be there for your people,"), 25, Ui.INK, true);
            body.addView(h);
            body.addView(Ui.text(this, Lang.t("from anywhere."), 25, Ui.VIOLET, true));
            body.addView(Ui.text(this, Lang.t("Help family on their phone, call, or meet with a link. Free."),
                    14, Ui.MUTED, false), Ui.wide(this, 8));
        }

        EditText name = null;
        if (signUpMode) {
            name = box(body, Lang.t("Your name"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 18);
            name.setText(savedName());
        }
        EditText email = box(body, Lang.t("Email"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, signUpMode ? 10 : 18);
        EditText pw = passwordBox(body, signUpMode ? Lang.t("Password (at least 8 characters)") : Lang.t("Password"));
        pw.setImeOptions(EditorInfo.IME_ACTION_DONE);

        TextView error = Ui.text(this, "", 14, RED, false);
        error.setVisibility(View.GONE);
        body.addView(error, Ui.wide(this, 10));

        Button go = bigButton(signUpMode ? Lang.t("Create account") : Lang.t("Sign in"), Ui.VIOLET, WHITE);
        body.addView(go, Ui.wide(this, 14));
        final EditText nameField = name;
        View.OnClickListener submit = v -> submit(nameField, email, pw, go, error);
        go.setOnClickListener(submit);
        pw.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_DONE) {
                submit.onClick(go);
                return true;
            }
            return false;
        });

        Button other = new Button(this);
        other.setText(signUpMode ? Lang.t("I already have an account") : Lang.t("Create a free account"));
        other.setAllCaps(false);
        other.setTypeface(Typeface.DEFAULT_BOLD);
        other.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        other.setTextColor(Ui.VIOLET);
        GradientDrawable ob = round(WHITE, 16);
        ob.setStroke(dp(2), 0xFFE4DDFA);
        other.setBackground(ob);
        other.setPadding(dp(12), dp(13), dp(12), dp(13));
        other.setOnClickListener(v -> {
            if (busy) return;
            signUpMode = !signUpMode;
            showAuth();
        });
        body.addView(other, Ui.wide(this, 10));

        if (!signUpMode) {
            TextView forgot = Ui.text(this, Lang.t("Forgot password?"), 14, Ui.MUTED, false);
            forgot.setGravity(Gravity.CENTER);
            forgot.setPadding(0, dp(12), 0, 0);
            forgot.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle(Lang.t("Forgot password?"))
                    .setMessage(Lang.t("Kindesk locks your saved data with your password, and nobody else has it, "
                            + "not even Kindesk. So it cannot be reset. You can create a new account with another "
                            + "email; your circle and meetings on this phone stay safe."))
                    .setPositiveButton(Lang.t("OK"), null)
                    .show());
            body.addView(forgot);
        }

        View spacer = new View(this);
        body.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));

        TextView skip = Ui.text(this, Lang.t("Skip for now"), 16, Ui.VIOLET, true);
        skip.setGravity(Gravity.CENTER);
        skip.setPadding(0, dp(18), 0, dp(6));
        skip.setOnClickListener(v -> {
            if (busy) return;
            prefs().edit().putBoolean("guest", true).apply();
            showHome();
        });
        body.addView(skip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout trust = new LinearLayout(this);
        trust.setGravity(Gravity.CENTER);
        trust.addView(new Icon(this, Icon.SHIELD, 0xFF7E3BED), new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView tt = Ui.text(this, Lang.t("Your password never leaves this phone."), 12, Ui.MUTED, false);
        tt.setPadding(dp(6), 0, 0, 0);
        trust.addView(tt);
        trust.setOnClickListener(v -> showPrivacy());
        body.addView(trust, Ui.wide(this, 4));

        scroll.addView(page);
        frame.addView(scroll);
    }

    /** Names drawn in the welcome picture: your saved circle, or a friendly example. */
    private String[] orbitNames() {
        List<Circle.Person> c = Circle.load(this);
        String[] out = {Lang.t("Papa"), Lang.t("Mummy"), Lang.t("Didi")};
        for (int i = 0; i < Math.min(3, c.size()); i++) out[i] = c.get(i).name;
        return out;
    }

    private void submit(EditText name, EditText email, EditText pw, Button go, TextView error) {
        if (busy) return;
        String n = name == null ? "" : name.getText().toString().trim();
        String e = email.getText().toString().trim();
        String p = pw.getText().toString();
        String problem = null;
        if (name != null && n.isEmpty()) problem = Lang.t("Type your name.");
        else if (!Account.looksLikeEmail(e)) problem = Lang.t("Type a valid email address.");
        else if (p.length() < Account.MIN_PASSWORD) problem = Lang.t("The password needs at least 8 characters.");
        if (problem != null) {
            error.setText(problem);
            error.setVisibility(View.VISIBLE);
            return;
        }
        error.setVisibility(View.GONE);
        busy = true;
        go.setEnabled(false);
        go.setText(Lang.t("Please wait…"));
        boolean up = signUpMode;
        Thread t = new Thread(() -> {
            String msg = null;
            try {
                Account acc = up ? Account.signUp(server(), e, p, getFilesDir())
                        : Account.signIn(server(), e, p, getFilesDir());
                try {
                    acc.sync(Planner.open(getFilesDir()));
                } catch (IOException | RuntimeException ignored) {
                    // Sync can happen later; the sign-in itself worked.
                }
            } catch (IOException | RuntimeException ex) {
                msg = ex.getMessage() == null ? Lang.t("Something went wrong. Check the internet and try again.")
                        : ex.getMessage();
            }
            String m = msg;
            runOnUiThread(() -> {
                busy = false;
                if (m != null) {
                    go.setEnabled(true);
                    go.setText(up ? Lang.t("Create account") : Lang.t("Sign in"));
                    error.setText(m);
                    error.setVisibility(View.VISIBLE);
                    return;
                }
                SharedPreferences.Editor ed = prefs().edit();
                if (up) ed.putString("name", n);
                else if (savedName().isEmpty()) ed.putString("name", nameFromEmail(e));
                ed.putBoolean("guest", false).apply();
                showHome();
            });
        }, "kindesk-signin");
        t.setDaemon(true);
        t.start();
    }

    private static String nameFromEmail(String email) {
        String s = email.contains("@") ? email.substring(0, email.indexOf('@')) : email;
        s = s.replaceAll("[._\\-0-9]+", " ").trim();
        if (s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // =================================================================== home

    // =================================================================== "Get ready" permissions page

    private static final int REQ_PERMS = 44;

    private boolean granted(String permission) {
        return checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Shown once after sign-in (and from Profile): the switches Kindesk needs, each explained in plain words.
     * Nothing is switched on without the person tapping it, and each one can be skipped.
     */
    private void showReady() {
        frame.setTag("ready");
        frame.removeAllViews();
        Ui.fitSystemBars(this, Ui.VIOLET, Ui.PAPER);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.PAPER);
        LinearLayout head = Ui.header(this, Lang.t("Phone check"),
                Lang.t("Turn these on once so meetings and remote help work smoothly on your {name}. You can change them "
                        + "any time.", PhoneCheck.brandName()));
        head.getChildAt(0).setOnClickListener(v -> readyDone());
        page.addView(head);
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(14), dp(16), dp(24));

        boolean sdk33 = android.os.Build.VERSION.SDK_INT >= 33;
        int problems = PhoneCheck.problems(this);
        LinearLayout sum = Ui.box(this);
        sum.setBackground(round(problems == 0 ? Ui.LIME : 0xFFFFF4E0, 16));
        sum.addView(Ui.text(this, problems == 0 ? "\u2705 " + Lang.t("Ready for remote help")
                : "\u26A0 " + Lang.t("{name} things can stop remote help on this phone", String.valueOf(problems)), 16,
                problems == 0 ? 0xFF000000 : 0xFF8A4B00, true));
        sum.addView(Ui.text(this, problems == 0 ? Lang.t("Everything Kindesk needs is on.")
                : Lang.t("Tap Fix on each one below. It opens the right page for your phone."), 13, Ui.MUTED, false),
                Ui.wide(this, 4));
        col.addView(sum);
        LinearLayout gap = new LinearLayout(this);
        col.addView(gap, new LinearLayout.LayoutParams(1, dp(10)));
        boolean stopped = PhoneCheck.remoteHelpStopped(this);
        col.addView(readyRow(Icon.SHIELD, Lang.t("Remote help switch"),
                stopped ? Lang.t("It is on, but this phone stopped it. Tap Fix \u2192 Kindesk remote help \u2192 switch OFF, "
                        + "then ON again.")
                        : Lang.t("Lets a family member you allow tap, swipe and type on this phone, for example to fill a form "
                        + "for you. Needed on the phone that gets help, and on every phone in a Kindesk Fleet."),
                RemoteControlService.isOn(this) && !stopped, stopped ? Lang.t("Fix") : Lang.t("Turn on"),
                v -> {
                    if (stopped) PhoneCheck.openAccessibility(this);
                    else explainRemoteHelp();
                }));
        col.addView(readyRow(Icon.EARPIECE, Lang.t("Battery: let Kindesk run"),
                Lang.t("Otherwise the phone stops Kindesk in the background and taps stop working. On the page that "
                        + "opens: {name}", Lang.t(PhoneCheck.batterySteps())),
                PhoneCheck.batteryFree(this), Lang.t("Fix"), v -> PhoneCheck.openBattery(this)));
        if (PhoneCheck.strictBrand()) {
            col.addView(readyRow(Icon.HOME, Lang.t("Auto-start"),
                    Lang.t("{name} phones need this so remote help keeps working. On the page that opens: ",
                            PhoneCheck.brandName()) + Lang.t(PhoneCheck.autoStartSteps()),
                    PhoneCheck.autoStartChecked(this), Lang.t("Fix"), v -> {
                        PhoneCheck.markAutoStartChecked(this);
                        PhoneCheck.openAutoStart(this);
                    }));
        }
        if (!PhoneCheck.backgroundDataOk(this)) {
            col.addView(readyRow(Icon.GLOBE, Lang.t("Mobile data in the background"),
                    Lang.t("Data saver is blocking Kindesk when you switch apps, so help freezes. Allow Kindesk."),
                    false, Lang.t("Fix"), v -> PhoneCheck.openBackgroundData(this)));
        }
        col.addView(readyRow(Icon.MIC, Lang.t("Microphone"),
                Lang.t("So people can hear you in meetings and while helping."),
                granted(android.Manifest.permission.RECORD_AUDIO),
                v -> requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO}, REQ_PERMS)));
        col.addView(readyRow(Icon.VIDEO, Lang.t("Camera"),
                Lang.t("So people can see you in video meetings. Kindesk never takes photos by itself."),
                granted(android.Manifest.permission.CAMERA),
                v -> requestPermissions(new String[] {android.Manifest.permission.CAMERA}, REQ_PERMS)));
        if (sdk33) {
            col.addView(readyRow(Icon.CHAT, Lang.t("Notifications"),
                    Lang.t("So you see when someone asks for help, a meeting starts, or the red Stop bar is on."),
                    granted("android.permission.POST_NOTIFICATIONS"),
                    v -> requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, REQ_PERMS)));
        }
        col.addView(readyRow(Icon.HAND, Lang.t("Show Stop button over other apps"),
                Lang.t("Keeps the red Stop button on top of every app while you share, so you can end it in one tap."),
                android.provider.Settings.canDrawOverlays(this), v -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (RuntimeException e) {
                        Toast.makeText(this, Lang.t("Open Settings → Apps → Kindesk → Display over other apps."),
                                Toast.LENGTH_LONG).show();
                    }
                }));
        LinearLayout note = Ui.box(this);
        note.addView(Ui.text(this, Lang.t("Screen sharing"), 15, Ui.INK, true));
        note.addView(Ui.text(this, Lang.t("Android asks every time you share your screen. That is Android's own safety "
                + "rule: tap Start now when you see it."), 13, Ui.MUTED, false), Ui.wide(this, 4));
        col.addView(note, Ui.wide(this, 10));

        Button done = bigButton(Lang.t("Done"), Ui.VIOLET, WHITE);
        done.setOnClickListener(v -> readyDone());
        col.addView(done, Ui.wide(this, 18));
        TextView later = Ui.centered(this, Lang.t("I'll do this later"), 14, Ui.MUTED, false);
        later.setPadding(0, dp(12), 0, dp(4));
        later.setOnClickListener(v -> readyDone());
        col.addView(later);
        scroll.addView(col);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        frame.addView(page);
    }

    private void readyDone() {
        prefs().edit().putBoolean("ready_seen", true).apply();
        showHome();
    }

    private View readyRow(int icon, String title, String sub, boolean on, View.OnClickListener turnOn) {
        return readyRow(icon, title, sub, on, Lang.t("Turn on"), turnOn);
    }

    private View readyRow(int icon, String title, String sub, boolean on, String action, View.OnClickListener turnOn) {
        LinearLayout row = Ui.box(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(round(on ? 0xFFF1EBFE : 0xFFECE4FC, 12));
        ic.addView(new Icon(this, icon, on ? 0xFF7E3BED : Ui.VIOLET), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        row.addView(ic, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.setPadding(dp(12), 0, dp(10), 0);
        txt.addView(Ui.text(this, title, 15, Ui.INK, true));
        txt.addView(Ui.text(this, sub, 12, Ui.MUTED, false), Ui.wide(this, 2));
        row.addView(txt, weight());
        if (on) {
            TextView ok = Ui.centered(this, "✓ " + Lang.t("On"), 13, 0xFF000000, true);
            ok.setPadding(dp(10), dp(6), dp(10), dp(6));
            ok.setBackground(round(Ui.LIME, 99));
            row.addView(ok);
        } else {
            Button b = bigButton(action, Ui.VIOLET, WHITE);
            b.setTextSize(13);
            b.setOnClickListener(turnOn);
            row.addView(b);
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrap.setPadding(0, 0, 0, dp(10));
        return wrap;
    }

    /** Google Play needs this plain explanation, and an "I agree", before sending people to the Accessibility setting. */
    private void explainRemoteHelp() {
        PhoneCheck.disclosureThenOpen(this);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_PERMS && "ready".equals(frame.getTag())) showReady();
    }

    private void showHome() {
        if (!prefs().getBoolean("ready_seen", false)) {
            showReady();
            return;
        }
        frame.setTag("home");
        frame.removeAllViews();
        Ui.fitSystemBars(this, Ui.VIOLET, WHITE);
        List<Circle.Person> circle = Circle.load(this);
        Circle.Person sel = null;
        for (Circle.Person p : circle) if (p.code.equals(selectedCode)) sel = p;
        if (sel == null && !circle.isEmpty()) {
            sel = circle.get(0);
            for (Circle.Person p : circle) if (p.lastUsed > sel.lastUsed) sel = p;
            selectedCode = sel.code;
        }

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.PAPER);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, 0, dp(20));

        // Purple header: greeting + your circle
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackground(bottomRounded(Ui.VIOLET, 36));
        head.setPadding(dp(20), dp(16), dp(20), dp(56));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout hello = new LinearLayout(this);
        hello.setOrientation(LinearLayout.VERTICAL);
        hello.addView(Ui.text(this, greeting(), 13, PALE, false));
        String name = savedName();
        hello.addView(Ui.text(this, name.isEmpty() ? Lang.t("Welcome") : name, 24, WHITE, true));
        top.addView(hello, weight());
        View me = profileAvatar(42, 16, 0x26FFFFFF, WHITE, true);
        me.setContentDescription(Lang.t("Profile"));
        me.setOnClickListener(v -> showProfile());
        top.addView(me);
        head.addView(top);

        head.addView(Ui.text(this, Lang.t("YOUR CIRCLE"), 13, PALE, true), Ui.wide(this, 18));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(4), dp(8), dp(4), 0);
        for (Circle.Person p : circle) {
            boolean on = p.code.equals(selectedCode);
            row.addView(circleChip(p, on), chipLp());
        }
        row.addView(addChip(), chipLp());
        hs.addView(row);
        head.addView(hs, Ui.wide(this, 2));
        col.addView(head);

        // White card for the chosen person (or how to start a circle)
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(WHITE, 24));
        card.setElevation(dp(6));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(dp(18), -dp(40), dp(18), 0);
        if (sel != null) {
            final Circle.Person who = sel;
            LinearLayout pr = new LinearLayout(this);
            pr.setGravity(Gravity.CENTER_VERTICAL);
            pr.addView(avatar(who.initial(), who.bg(), who.fg(), 44, 18));
            LinearLayout pt = new LinearLayout(this);
            pt.setOrientation(LinearLayout.VERTICAL);
            pt.setPadding(dp(12), 0, 0, 0);
            pt.addView(Ui.text(this, who.name, 17, Ui.INK, true));
            pt.addView(Ui.text(this, Lang.t("In your circle"), 12, 0xFF7E3BED, true));
            pr.addView(pt, weight());
            card.addView(pr);
            LinearLayout br = new LinearLayout(this);
            Button help = bigButton(Lang.t("Help {name}", who.name), Ui.VIOLET, WHITE);
            help.setOnClickListener(v -> helpPerson(who));
            Button call = bigButton(Lang.t("Call"), Ui.SOFT, Ui.VIOLET);
            call.setOnClickListener(v -> callPerson(who));
            LinearLayout.LayoutParams h1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f);
            h1.rightMargin = dp(8);
            br.addView(help, h1);
            br.addView(call, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(br, Ui.wide(this, 14));
        } else {
            card.addView(Ui.text(this, Lang.t("Add your family"), 17, Ui.INK, true));
            card.addView(Ui.text(this, Lang.t("Save Papa, Mummy or anyone you help. Next time, just tap their name "
                    + "instead of typing a code."), 13, Ui.MUTED, false), Ui.wide(this, 4));
            Button add = bigButton(Lang.t("Add someone"), Ui.VIOLET, WHITE);
            add.setOnClickListener(v -> askAdd());
            card.addView(add, Ui.wide(this, 12));
        }
        col.addView(card, clp);

        // A session kept running in the background: always visible, one tap to return or end it.
        MeetingSession running = MeetingSession.current;
        if (running != null) {
            LinearLayout rb = new LinearLayout(this);
            rb.setOrientation(LinearLayout.HORIZONTAL);
            rb.setGravity(Gravity.CENTER_VERTICAL);
            rb.setBackground(round(Ui.LIME, 18));
            rb.setPadding(dp(16), dp(10), dp(10), dp(10));
            String what = running.mode == null || running.mode.isEmpty() ? Lang.t("Session") : Lang.t(running.mode);
            rb.addView(Ui.text(this, "\u25CF " + Lang.t("{name} is running", what), 15, 0xFF000000, true), weight());
            Button back = bigButton(Lang.t("Return"), 0xFF14112E, WHITE);
            back.setTextSize(13);
            back.setOnClickListener(v -> startActivity(new Intent(this, MeetingActivity.class)));
            rb.addView(back);
            Button end = bigButton(Lang.t("End"), 0xFFE5484D, WHITE);
            end.setTextSize(13);
            end.setOnClickListener(v -> {
                MeetingSession s = MeetingSession.current;
                if (s != null) s.leave();
                showHome();
            });
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.leftMargin = dp(6);
            rb.addView(end, elp);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(dp(18), dp(14), dp(18), 0);
            col.addView(rb, rlp);
        }

        // Four simple tiles
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(18), dp(18), dp(18), 0);
        LinearLayout r1 = new LinearLayout(this);
        r1.addView(tile(Icon.VIDEO, Ui.VIOLET, 0xFFECE4FC, Lang.t("New meeting"), v -> startActivity(
                new Intent(this, MeetingActivity.class).putExtra(MeetingActivity.EXTRA_NEW_MEETING, true))), half(true));
        r1.addView(tile(Icon.SHARE, 0xFFB85F06, 0xFFFCEBD9, Lang.t("Share & See"), v -> showShareAndSee()), half(false));
        grid.addView(r1);
        LinearLayout r2 = new LinearLayout(this);
        r2.addView(tile(Icon.HELP, 0xFF5B21B6, 0xFFF1EBFE, Lang.t("Remote help"), v -> showRemoteHelp()), half(true));
        r2.addView(tile(Icon.PEOPLE, 0xFF1F55B5, 0xFFE0EAFB, Lang.t("Kindesk Fleet"),
                v -> startActivity(new Intent(this, MeetingActivity.class).putExtra(MeetingActivity.EXTRA_FLEET, true))),
                half(false));
        grid.addView(r2, Ui.wide(this, 10));
        LinearLayout r3 = new LinearLayout(this);
        r3.addView(tile(Icon.CALENDAR, 0xFF5E5A78, 0xFFEDEBF5, Lang.t("Schedule"),
                v -> startActivity(new Intent(this, PlannerActivity.class))),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        grid.addView(r3, Ui.wide(this, 10));
        col.addView(grid);

        // Kindesk Tools banner
        LinearLayout tb = new LinearLayout(this);
        tb.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable tg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] {0xFF14112E, 0xFF3A1E8C});
        tg.setCornerRadius(dp(20));
        tb.setBackground(tg);
        tb.setPadding(dp(18), dp(16), dp(18), dp(16));
        TextView tt = Ui.text(this, Lang.t("Kindesk Tools"), 17, WHITE, true);
        tb.addView(tt);
        tb.addView(Ui.text(this, Lang.t("Task tracker, meeting pack, Phone Doctor, Guide maker, setup recipes and more: "
                + "tools that do the work for you."), 13, 0xFFD9D2FF, false), Ui.wide(this, 4));
        TextView tgo = Ui.text(this, Lang.t("See all tools") + "  \u2192", 14, 0xFF7FF0E5, true);
        tgo.setPadding(0, dp(10), 0, 0);
        tb.addView(tgo);
        tb.setClickable(true);
        tb.setOnClickListener(v -> showTools());
        LinearLayout.LayoutParams tbl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tbl.setMargins(dp(18), dp(16), dp(18), 0);
        col.addView(tb, tbl);

        TextView safe = Ui.centered(this, Lang.t("Nothing happens until you tap Allow. Banking screens stay hidden."),
                12, Ui.MUTED, false);
        safe.setPadding(dp(24), dp(12), dp(24), 0);
        safe.setOnClickListener(v -> showPrivacy());
        col.addView(safe);

        scroll.addView(col);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        page.addView(bottomNav("home"));
        frame.addView(page);
    }

    private String greeting() {
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        if (h < 12) return Lang.t("Good morning");
        if (h < 17) return Lang.t("Good afternoon");
        return Lang.t("Good evening");
    }

    // ------------------------------------------------------------------ circle actions

    /** Helping a saved person: they share their phone to you (they tap "I need help" and choose you). */
    private void helpPerson(Circle.Person p) {
        String me = savedName().isEmpty() ? Lang.t("me") : savedName();
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Help {name}", p.name))
                .setMessage(Lang.t("Ask {name} to open Kindesk, tap I need help and choose you. Then tap Connect. "
                        + "{name} will tap Allow before you can control the phone.", p.name))
                .setPositiveButton(Lang.t("Connect"), (d, w) -> {
                    Circle.touch(this, p);
                    startActivity(new Intent(this, MeetingActivity.class)
                            .putExtra(MeetingActivity.EXTRA_VIEW_CODE, p.code));
                })
                .setNeutralButton(Lang.t("Send a message"), (d, w) -> share(Lang.t("Send a message"),
                        p.name + ", " + me + " " + "can help with your phone now. Open Kindesk, tap \"I need help\" "
                                + "and choose " + me + "."))
                .setNegativeButton(Lang.t("Not now"), null)
                .show();
    }

    /** A video call: starts a new meeting and opens the share menu to send the link. */
    private void callPerson(Circle.Person p) {
        Circle.touch(this, p);
        startActivity(new Intent(this, MeetingActivity.class).putExtra(MeetingActivity.EXTRA_NEW_MEETING, true));
    }

    private void askForHelp() {
        List<Circle.Person> circle = Circle.load(this);
        if (circle.isEmpty()) {
            startActivity(new Intent(this, MeetingActivity.class).putExtra(MeetingActivity.EXTRA_GET_HELP, true));
            return;
        }
        String[] items = new String[circle.size() + 1];
        for (int i = 0; i < circle.size(); i++) items[i] = circle.get(i).name;
        items[circle.size()] = Lang.t("Someone else (show a code)");
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Who should help you?"))
                .setItems(items, (d, which) -> {
                    Intent i = new Intent(this, MeetingActivity.class);
                    if (which < circle.size()) {
                        Circle.Person p = circle.get(which);
                        Circle.touch(this, p);
                        i.putExtra(MeetingActivity.EXTRA_HELP_CODE, p.code)
                                .putExtra(MeetingActivity.EXTRA_HELP_WITH, p.name);
                    } else {
                        i.putExtra(MeetingActivity.EXTRA_GET_HELP, true);
                    }
                    startActivity(i);
                })
                .show();
    }

    private void askAdd() {
        EditText n = Ui.input(this, Lang.t("Name, e.g. Papa"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Add to your circle"))
                .setMessage(Lang.t("You will both keep one private code. Send it to them once, or type the code they "
                        + "sent you."))
                .setView(padded(n))
                .setPositiveButton(Lang.t("Create & send code"), (d, w) -> {
                    Circle.Person p = Circle.add(this, n.getText().toString(), null);
                    if (p == null) {
                        Toast.makeText(this, Lang.t("Type a name."), Toast.LENGTH_LONG).show();
                        return;
                    }
                    selectedCode = p.code;
                    refresh();
                    share(Lang.t("Send code"), Circle.inviteText(savedName(), p.code));
                })
                .setNeutralButton(Lang.t("I have a code"), (d, w) -> askCode(n.getText().toString()))
                .setNegativeButton(Lang.t("Not now"), null)
                .show();
    }

    private void askCode(String name) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText n = Ui.input(this, Lang.t("Their name"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        n.setText(name);
        EditText c = Ui.input(this, Lang.t("Code they sent you"), InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        box.addView(n);
        box.addView(c, Ui.wide(this, 8));
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("I have a code"))
                .setView(padded(box))
                .setPositiveButton(Lang.t("Add"), (d, w) -> {
                    Circle.Person p = Circle.add(this, n.getText().toString(), c.getText().toString());
                    if (p == null) {
                        Toast.makeText(this, Lang.t("Check the name and the code."), Toast.LENGTH_LONG).show();
                        return;
                    }
                    selectedCode = p.code;
                    refresh();
                })
                .setNegativeButton(Lang.t("Not now"), null)
                .show();
    }

    private void personMenu(Circle.Person p) {
        String[] items = {Lang.t("Help {name}", p.name), Lang.t("Call"), Lang.t("Send code again"),
                Lang.t("Rename"), Lang.t("Remove from circle")};
        new AlertDialog.Builder(this)
                .setTitle(p.name)
                .setItems(items, (d, which) -> {
                    if (which == 0) helpPerson(p);
                    else if (which == 1) callPerson(p);
                    else if (which == 2) share(Lang.t("Send code"), Circle.inviteText(savedName(), p.code));
                    else if (which == 3) {
                        EditText e = Ui.input(this, Lang.t("Name"), InputType.TYPE_CLASS_TEXT
                                | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
                        e.setText(p.name);
                        new AlertDialog.Builder(this).setTitle(Lang.t("Rename")).setView(padded(e))
                                .setPositiveButton(Lang.t("OK"), (d2, w2) -> {
                                    Circle.rename(this, p, e.getText().toString());
                                    refresh();
                                })
                                .setNegativeButton(Lang.t("Not now"), null).show();
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle(Lang.t("Remove {name}?", p.name))
                                .setMessage(Lang.t("Their private code is deleted from this phone."))
                                .setPositiveButton(Lang.t("Remove"), (d2, w2) -> {
                                    Circle.remove(this, p);
                                    if (p.code.equals(selectedCode)) selectedCode = null;
                                    refresh();
                                })
                                .setNegativeButton(Lang.t("Not now"), null).show();
                    }
                })
                .show();
    }

    private void refresh() {
        if ("circle".equals(frame.getTag())) showCircle();
        else showHome();
    }

    // =================================================================== Kindesk Tools (the tools store)

    /** Every tool: what work it saves, for whom, its price, and a switch (or "tell me first" if coming soon). */
    private void showTools() {
        frame.setTag("tools");
        frame.removeAllViews();
        Ui.fitSystemBars(this, Ui.VIOLET, Ui.PAPER);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.PAPER);
        LinearLayout head = Ui.header(this, Lang.t("Kindesk Tools"),
                Lang.t("Switch on the tools you need. All free during the launch."));
        head.getChildAt(0).setOnClickListener(v -> showHome());
        page.addView(head);
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(12), dp(16), dp(28));
        col.addView(planCard(), Ui.wide(this, 2));
        int ready = 0;
        for (Tools.Tool t : Tools.ALL) if (t.ready) ready++;
        col.addView(Ui.text(this, Lang.t("{name} tools ready now · more coming", String.valueOf(ready)), 13, Ui.MUTED, true));
        for (String module : Tools.MODULES) {
            TextView h = Ui.text(this, Lang.t(module).toUpperCase(java.util.Locale.ROOT), 12, Ui.VIOLET, true);
            h.setLetterSpacing(0.08f);
            h.setPadding(dp(4), dp(18), 0, dp(6));
            col.addView(h);
            for (Tools.Tool t : Tools.ALL) {
                if (!t.module.equals(module)) continue;
                col.addView(toolCard(t), Ui.wide(this, 8));
            }
        }
        TextView note = Ui.text(this, Lang.t("Prices shown are for after the launch. Your phone's data stays on your phone; "
                + "no tool sells or shows ads with your data."), 12, Ui.MUTED, false);
        note.setPadding(dp(4), dp(18), dp(4), 0);
        col.addView(note);
        scroll.addView(col);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        frame.addView(page);
    }

    /** Your plan, AI credits this month, and a way to the plans page. */
    private View planCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {0xFF7E3BED, 0xFF3A1E8C});
        g.setCornerRadius(dp(18));
        c.setBackground(g);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        String plan = Plans.planName(Plans.plan(this));
        c.addView(Ui.text(this, Lang.t("Your plan") + ": " + Lang.t(plan)
                + (Plans.launch(this) ? " · " + Lang.t("Launch offer") : ""), 15, WHITE, true));
        c.addView(Ui.text(this, Plans.launch(this)
                ? Lang.t("All Premium tools are free until {name}.", Plans.freeUntil(this))
                : Plans.premium(this) ? Lang.t("Premium tools included.") : Lang.t("Free tools included. Upgrade for AI and business tools."),
                12, 0xFFE4DBFF, false), Ui.wide(this, 2));
        int used = Plans.used(this);
        int limit = Math.max(1, Plans.limit(this));
        c.addView(Ui.text(this, Lang.t("AI credits this month") + ": " + used + " / " + limit, 12, 0xFFE4DBFF, true),
                Ui.wide(this, 8));
        LinearLayout bar = new LinearLayout(this);
        bar.setBackground(round(0x44FFFFFF, 99));
        View fill = new View(this);
        fill.setBackground(round(0xFF7FF0E5, 99));
        bar.addView(fill, new LinearLayout.LayoutParams(0, dp(6), Math.max(0.02f, Math.min(1f, used / (float) limit))));
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, dp(6), Math.max(0f, 1f - used / (float) limit)));
        c.addView(bar, Ui.wide(this, 4));
        TextView go = Ui.text(this, Lang.t("See plans and recharge") + "  \u2192", 14, 0xFF7FF0E5, true);
        go.setPadding(0, dp(10), 0, 0);
        c.addView(go);
        c.setClickable(true);
        c.setOnClickListener(v -> showPlans());
        return c;
    }

    // =================================================================== Kindesk Plans

    /**
     * Free forever: everything that costs us little. Premium: what costs money every time (AI, big servers) and
     * business tools. Recharge with Kins for more. Payments open after the launch offer.
     */
    private void showPlans() {
        frame.setTag("plans");
        frame.removeAllViews();
        Ui.fitSystemBars(this, Ui.VIOLET, Ui.PAPER);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.PAPER);
        LinearLayout head = Ui.header(this, Lang.t("Kindesk Plans"),
                Lang.t("Free for families forever. Pay only for the tools that cost money."));
        head.getChildAt(0).setOnClickListener(v -> showTools());
        page.addView(head);
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(12), dp(16), dp(28));
        if (Plans.launch(this)) {
            TextView offer = Ui.text(this, Lang.t("Launch offer: every Premium tool is free until {name}. No payment needed now.",
                    Plans.freeUntil(this)), 14, 0xFF5B21B6, true);
            offer.setBackground(round(0xFFF1EBFE, 16));
            offer.setPadding(dp(14), dp(12), dp(14), dp(12));
            col.addView(offer);
        }
        String mine = Plans.plan(this);
        col.addView(planOption("free", "Free", Lang.t("Forever"), new String[] {
                "Remote help for family (Allow, Stop, access levels)", "Meetings up to 40 minutes, 25 people",
                "Share & See", "Phone Doctor, Call guard, Task tracker, Meeting pack, Guide maker",
                "Kindesk Fleet up to 5 phones", "20 AI credits a month (translation)"}, mine), Ui.wide(this, 12));
        col.addView(planOption("care", "Kindesk Care", "₹299 / " + Lang.t("month"), new String[] {
                "Everything in Free", "Teach mode, Scam Radar family alert, Document reader (coming soon)",
                "Priority help from a Kindesk Sathi", "120 AI credits a month"}, mine), Ui.wide(this, 10));
        col.addView(planOption("pro", "Kindesk Pro", "₹499 / " + Lang.t("month"), new String[] {
                "Everything in Free", "AI minutes, Live translation, Ask your meeting",
                "Meetings up to 3 hours, 300 people", "Kindesk Fleet with Setup recipes, many phones",
                "400 AI credits a month"}, mine), Ui.wide(this, 10));
        col.addView(planOption("institution", "Institution", "₹15,000 / " + Lang.t("year"), new String[] {
                "Pro for the whole college, school or office", "Class quiz and attendance (coming soon)",
                "3,000 AI credits a month", "Help with setup"}, mine), Ui.wide(this, 10));

        TextView kh = Ui.text(this, Lang.t("RECHARGE WITH KINS"), 12, Ui.VIOLET, true);
        kh.setLetterSpacing(0.08f);
        kh.setPadding(dp(4), dp(22), 0, dp(6));
        col.addView(kh);
        col.addView(Ui.text(this, Lang.t("Need more AI or a longer meeting just once? Recharge, like a mobile recharge."),
                13, Ui.MUTED, false));
        String[][] packs = {{"Chai", "₹29", "100 Kins"}, {"Popular", "₹39", "150 Kins"}, {"Family", "₹99", "420 Kins"},
                {"Pro", "₹199", "900 Kins"}};
        LinearLayout pr = null;
        for (int i = 0; i < packs.length; i++) {
            if (i % 2 == 0) {
                pr = new LinearLayout(this);
                col.addView(pr, Ui.wide(this, 8));
            }
            LinearLayout k = Ui.box(this);
            k.addView(Ui.text(this, Lang.t(packs[i][0]), 13, Ui.MUTED, true));
            k.addView(Ui.text(this, packs[i][1], 22, Ui.INK, true));
            k.addView(Ui.text(this, packs[i][2], 13, Ui.VIOLET, true));
            LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i % 2 == 1) kl.leftMargin = dp(8);
            pr.addView(k, kl);
        }
        col.addView(Ui.text(this, Lang.t("1 AI minutes = 10 credits · 1 question = 3 · 1 translated caption = 1"), 12,
                Ui.MUTED, false), Ui.wide(this, 10));
        Button pay = bigButton(Plans.launch(this) ? Lang.t("Payments open after the launch offer")
                : Lang.t("Payments open soon"), Ui.SOFT, Ui.VIOLET);
        pay.setOnClickListener(v -> {
            prefs().edit().putBoolean("want_payments", true).apply();
            Toast.makeText(this, Lang.t("We'll tell you when payments open. Until then, enjoy everything free."),
                    Toast.LENGTH_LONG).show();
        });
        col.addView(pay, Ui.wide(this, 16));
        col.addView(Ui.text(this, Lang.t("Schools and offices: write to us for an Institution plan; we turn it on for "
                + "your account."), 12, Ui.MUTED, false), Ui.wide(this, 8));
        scroll.addView(col);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        frame.addView(page);
        Plans.refresh(this, server(), () -> runOnUiThread(() -> {
            // Show fresh numbers if the person is still here.
        }));
    }

    private View planOption(String id, String name, String price, String[] items, String mine) {
        LinearLayout c = Ui.box(this);
        boolean current = id.equals(mine);
        if (current) {
            GradientDrawable g = round(WHITE, 18);
            g.setStroke(dp(2), Ui.VIOLET);
            c.setBackground(g);
        }
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.text(this, Lang.t(name), 17, Ui.INK, true), weight());
        top.addView(Ui.text(this, price, 15, Ui.VIOLET, true));
        c.addView(top);
        if (current) c.addView(Ui.text(this, "\u2713 " + Lang.t("Your plan"), 12, 0xFF5B21B6, true), Ui.wide(this, 2));
        for (String it : items) {
            c.addView(Ui.text(this, "•  " + Lang.t(it), 13, Ui.INK, false), Ui.wide(this, 4));
        }
        return c;
    }

    private View toolCard(Tools.Tool t) {
        LinearLayout c = Ui.box(this);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(Ui.text(this, Lang.t(t.name), 16, Ui.INK, true));
        String label = !t.premium ? Lang.t("Free")
                : !t.ready ? Lang.t("Coming soon") + " · " + Lang.t(t.plan)
                : Plans.launch(this) ? Lang.t("Premium · free in the launch offer")
                : Plans.premium(this) ? Lang.t("Included in your plan") : Lang.t("Premium") + " · " + Lang.t(t.plan);
        TextView price = Ui.text(this, label, 11, !t.ready ? 0xFF8A4705 : t.premium ? Ui.VIOLET : 0xFF5B21B6, true);
        txt.addView(price, Ui.wide(this, 2));
        top.addView(txt, weight());
        if (!t.ready) {
            boolean asked = Tools.wanted(this, t.id);
            Button want = Ui.button(this, asked ? "\u2713 " + Lang.t("Asked") : Lang.t("Tell me first"), !asked);
            want.setTextSize(12);
            want.setEnabled(!asked);
            want.setOnClickListener(v -> {
                Tools.want(this, t.id);
                Toast.makeText(this, Lang.t("We'll tell you as soon as it's ready."), Toast.LENGTH_SHORT).show();
                showTools();
            });
            top.addView(want);
        } else if (Tools.CALL_GUARD.equals(t.id) || Tools.NOTES.equals(t.id)) {
            top.addView(Ui.text(this, "\u2713 " + Lang.t("Always on"), 13, 0xFF5B21B6, true));
        } else if (t.premium && !Plans.premium(this)) {
            Button up = Ui.button(this, Lang.t("Upgrade"), true);
            up.setTextSize(12);
            up.setOnClickListener(v -> showPlans());
            top.addView(up);
        } else {
            android.widget.Switch sw = new android.widget.Switch(this);
            sw.setChecked(Tools.on(this, t.id));
            sw.setOnCheckedChangeListener((b, on) -> Tools.set(this, t.id, on));
            top.addView(sw);
        }
        c.addView(top);
        c.addView(Ui.text(this, Lang.t(t.does), 13, Ui.INK, false), Ui.wide(this, 8));
        c.addView(Ui.text(this, Lang.t("For") + ": " + Lang.t(t.forWho), 12, Ui.MUTED, false), Ui.wide(this, 4));
        if (t.ready) {
            c.addView(Ui.text(this, Lang.t("Where") + ": " + Lang.t(whereIs(t.id)), 12, Ui.VIOLET, false), Ui.wide(this, 2));
        }
        if ("docreader".equals(t.id) && Tools.usable(this, t.id)) {
            Button read = Ui.button(this, "\uD83D\uDCC4 " + Lang.t("Read a paper now"), true);
            read.setOnClickListener(v -> {
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.setType("image/*");
                try {
                    startActivityForResult(Intent.createChooser(pick, Lang.t("Photo of the paper")), REQ_DOC);
                } catch (RuntimeException e) {
                    Toast.makeText(this, Lang.t("No photo picker on this phone."), Toast.LENGTH_SHORT).show();
                }
            });
            c.addView(read, Ui.wide(this, 10));
        }
        return c;
    }

    private static String whereIs(String id) {
        switch (id) {
            case Tools.TASKS:
                return "In a meeting: More → Task tracker";
            case Tools.PACK:
                return "Offered when you end a meeting, or More → Share meeting pack";
            case Tools.NOTES:
                return "In a meeting: More → Take meeting notes";
            case Tools.GUIDE:
                return "Share & See → Show my screen → Start a guide";
            case Tools.DOCTOR:
                return "Helping someone: More → Phone Doctor";
            case Tools.CALL_GUARD:
                return "Works by itself on every Allow question";
            case Tools.AI_MINUTES:
                return "In a meeting: More → AI minutes (turn on notes and captions first)";
            case Tools.TRANSLATE:
                return "In a meeting: More → Translate captions";
            case Tools.ASK:
                return "In a meeting: More → Ask about this meeting";
            case "pointer":
                return "Watching a shared screen: the Draw button in the corner";
            case "guides":
                return "Helping someone (in control): More → Teach mode";
            case "scamradar":
                return "Works by itself for everyone in your family circle";
            case "docreader":
                return "Here: Read a paper now · Helping someone: More → Read & explain this screen";
            case "classquiz":
                return "In a meeting or Fleet room (host): More → Class quiz";
            default:
                return "Kindesk Fleet room → Setup recipes";
        }
    }

    /**
     * Remote help, one phone with one phone, both sides in one place: get help on this phone (someone controls it
     * after Allow), or give help (control their phone, full screen). Many phones at once is Kindesk Fleet.
     */
    private void showRemoteHelp() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(6), dp(18), dp(4));
        final AlertDialog[] dialog = new AlertDialog[1];
        box.addView(choiceCard(Icon.HELP, 0xFF5B21B6, 0xFFF1EBFE, Lang.t("Get help on this phone"),
                Lang.t("Someone you trust sees your screen and can tap on it, only after you tap Allow."), v -> {
                    dialog[0].dismiss();
                    int n = PhoneCheck.problems(this);
                    if (n == 0) {
                        askForHelp();
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle(Lang.t("Quick phone check"))
                            .setMessage(Lang.t("{name} things on this phone can stop remote help (common on {brand} "
                                    + "phones). Fix them now so your helper's taps work.", String.valueOf(n))
                                    .replace("{brand}", PhoneCheck.brandName()))
                            .setPositiveButton(Lang.t("Check now"), (d, w) -> showReady())
                            .setNegativeButton(Lang.t("Continue anyway"), (d, w) -> askForHelp())
                            .show();
                }));
        box.addView(choiceCard(Icon.VIEW, Ui.VIOLET, 0xFFECE4FC, Lang.t("Help someone"),
                Lang.t("Their phone opens full screen on yours. Tap on it to help, like sitting next to them."), v -> {
                    dialog[0].dismiss();
                    askGiveHelp();
                }), Ui.wide(this, 10));
        TextView fleet = Ui.text(this, Lang.t("Many phones at once? Use Kindesk Fleet."), 12, Ui.MUTED, false);
        fleet.setPadding(dp(4), dp(12), 0, 0);
        box.addView(fleet);
        dialog[0] = new AlertDialog.Builder(this)
                .setTitle(Lang.t("Remote help"))
                .setView(box)
                .setNegativeButton(Lang.t("Not now"), null)
                .show();
    }

    /** Give help: a person from the circle (their private code), or anyone with the code they show. */
    private void askGiveHelp() {
        List<Circle.Person> circle = Circle.load(this);
        String[] items = new String[circle.size() + 1];
        for (int i = 0; i < circle.size(); i++) items[i] = circle.get(i).name;
        items[circle.size()] = Lang.t("Someone else (type their code)");
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Who do you want to help?"))
                .setItems(items, (d, which) -> {
                    if (which < circle.size()) {
                        Circle.Person p = circle.get(which);
                        Circle.touch(this, p);
                        startActivity(new Intent(this, MeetingActivity.class)
                                .putExtra(MeetingActivity.EXTRA_VIEW_CODE, p.code));
                    } else {
                        startActivity(new Intent(this, MeetingActivity.class)
                                .putExtra(MeetingActivity.EXTRA_VIEW_PHONE, true));
                    }
                })
                .show();
    }

    /** Both sides of a screen share in one place: show my screen, or see someone's with their code. */
    private void showShareAndSee() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(6), dp(18), dp(4));
        final AlertDialog[] dialog = new AlertDialog[1];
        box.addView(choiceCard(Icon.SHARE, 0xFFB85F06, 0xFFFCEBD9, Lang.t("Show my screen"),
                Lang.t("Kindesk gives you a code. Send it, and others see your screen."), v -> {
                    dialog[0].dismiss();
                    startActivity(new Intent(this, MeetingActivity.class).putExtra(MeetingActivity.EXTRA_SHARE_SCREEN, true));
                }));
        box.addView(choiceCard(Icon.JOIN, 0xFF2F6FDB, 0xFFE0EAFB, Lang.t("See a screen"),
                Lang.t("Type the code someone sent you to see their screen or join their meeting."), v -> {
                    dialog[0].dismiss();
                    askJoin();
                }), Ui.wide(this, 10));
        dialog[0] = new AlertDialog.Builder(this)
                .setTitle(Lang.t("Share & See"))
                .setView(box)
                .setNegativeButton(Lang.t("Not now"), null)
                .show();
    }

    private View choiceCard(int icon, int fg, int bg, String title, String sub, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = round(WHITE, 16);
        g.setStroke(dp(1), LINE);
        c.setBackground(g);
        c.setPadding(dp(12), dp(14), dp(12), dp(14));
        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(round(bg, 12));
        ic.addView(new Icon(this, icon, fg), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        c.addView(ic, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(12), 0, 0, 0);
        t.addView(Ui.text(this, title, 16, Ui.INK, true));
        t.addView(Ui.text(this, sub, 12, Ui.MUTED, false), Ui.wide(this, 2));
        c.addView(t, weight());
        c.setClickable(true);
        c.setOnClickListener(click);
        return c;
    }

    private void askJoin() {
        EditText code = Ui.input(this, Lang.t("Paste the link or type the code"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                        | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Join meeting"))
                .setView(padded(code))
                .setPositiveButton(Lang.t("Join"), (d, w) -> startActivity(new Intent(this, MeetingActivity.class)
                        .putExtra(MeetingActivity.EXTRA_JOIN_CODE, code.getText().toString())))
                .setNegativeButton(Lang.t("Not now"), null)
                .show();
    }

    // =================================================================== circle page

    private void showCircle() {
        frame.setTag("circle");
        frame.removeAllViews();
        Ui.fitSystemBars(this, Ui.PAPER, WHITE);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(18), dp(20), dp(20));
        col.addView(Ui.text(this, Lang.t("Your circle"), 26, Ui.INK, true));
        col.addView(Ui.text(this, Lang.t("People you help or who help you. Each has a private code that only "
                + "your two phones keep."), 14, Ui.MUTED, false), Ui.wide(this, 4));
        List<Circle.Person> circle = Circle.load(this);
        for (Circle.Person p : circle) {
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable g = round(WHITE, 18);
            g.setStroke(dp(1), LINE);
            r.setBackground(g);
            r.setPadding(dp(14), dp(12), dp(14), dp(12));
            r.addView(avatar(p.initial(), p.bg(), p.fg(), 46, 18));
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setPadding(dp(12), 0, 0, 0);
            t.addView(Ui.text(this, p.name, 16, Ui.INK, true));
            t.addView(Ui.text(this, p.lastUsed > 0 ? Lang.t("Last used") + " " + Planner.when(p.lastUsed) : "", 12,
                    Ui.MUTED, false));
            r.addView(t, weight());
            r.addView(Ui.text(this, "›", 22, HINT, false));
            r.setClickable(true);
            r.setOnClickListener(v -> personMenu(p));
            col.addView(r, Ui.wide(this, 12));
        }
        Button add = bigButton("+ " + Lang.t("Add someone"), Ui.VIOLET, WHITE);
        add.setOnClickListener(v -> askAdd());
        col.addView(add, Ui.wide(this, 18));
        scroll.addView(col);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        page.addView(bottomNav("circle"));
        frame.addView(page);
    }

    // =================================================================== profile page

    private void showProfile() {
        frame.setTag("profile");
        frame.removeAllViews();
        Ui.fitSystemBars(this, Ui.VIOLET, WHITE);
        Account acc = Account.load(getFilesDir());
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.PAPER);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, 0, dp(20));

        // Purple header with the photo
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.setBackground(bottomRounded(Ui.VIOLET, 36));
        head.setPadding(dp(20), dp(24), dp(20), dp(26));
        FrameLayout ph = new FrameLayout(this);
        ph.addView(profileAvatar(104, 40, WHITE, Ui.VIOLET, false), new FrameLayout.LayoutParams(dp(104), dp(104)));
        FrameLayout cam = new FrameLayout(this);
        GradientDrawable cb = oval(Ui.TEAL);
        cb.setStroke(dp(3), Ui.VIOLET);
        cam.setBackground(cb);
        cam.addView(new Icon(this, Icon.VIDEO, 0xFF06302C), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        ph.addView(cam, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM | Gravity.END));
        ph.setClickable(true);
        ph.setContentDescription(Lang.t("Change photo"));
        ph.setOnClickListener(v -> askPhoto());
        head.addView(ph, new LinearLayout.LayoutParams(dp(108), dp(108)));
        String name = savedName();
        head.addView(Ui.centered(this, name.isEmpty() ? Lang.t("Add your name") : name, 24, WHITE, true), Ui.wide(this, 12));
        String about = Profile.about(this);
        head.addView(Ui.centered(this, about.isEmpty() ? (acc != null ? acc.email : Lang.t("Not signed in")) : about,
                14, PALE, false), Ui.wide(this, 2));
        TextView edit = Ui.text(this, Lang.t("Edit profile"), 14, WHITE, true);
        edit.setBackground(round(0x33FFFFFF, 16));
        edit.setPadding(dp(18), dp(8), dp(18), dp(8));
        edit.setOnClickListener(v -> editProfile());
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(14);
        head.addView(edit, elp);
        col.addView(head);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(6), dp(18), 0);
        col.addView(body);

        body.addView(section(Lang.t("ACCOUNT")));
        LinearLayout a = group();
        if (acc != null) {
            a.addView(profileRow(Lang.t("Email") + ": " + acc.email, null));
            a.addView(profileRow(Lang.t("Account and sync"), v -> startActivity(
                    new Intent(this, PlannerActivity.class).putExtra("tab", "account"))));
            a.addView(profileRow(Lang.t("Sign out"), v -> signOutOrIn(acc)));
        } else {
            a.addView(profileRow(Lang.t("Sign in or create account"), v -> signOutOrIn(null)));
        }
        body.addView(a);

        body.addView(section(Lang.t("PRIVACY AND SECURITY")));
        LinearLayout pr = group();
        pr.addView(switchRow(Lang.t("Lock Kindesk with my screen lock"),
                Lang.t("Ask for your fingerprint, PIN or pattern when Kindesk opens."), Profile.appLock(this), on -> {
                    if (!on) {
                        Profile.setAppLock(this, false);
                        showProfile();
                        return;
                    }
                    if (!Profile.phoneHasLock(this)) {
                        Toast.makeText(this, Lang.t("Set a screen lock in your phone's Settings first."),
                                Toast.LENGTH_LONG).show();
                        showProfile();
                        return;
                    }
                    confirmWithLock(REQ_LOCK_ON);
                }));
        pr.addView(switchRow(Lang.t("Let people outside my circle control this phone"),
                Lang.t("Off is safest: others can only watch. Turn on only for shop, college or Fleet phones."),
                Profile.outsideControl(this), on -> {
                    if (!on) {
                        Profile.setOutsideControl(this, false);
                        showProfile();
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle(Lang.t("Are you sure?"))
                            .setMessage(Lang.t("Then anyone with a code you show could ask to tap and type on this phone. "
                                    + "Scammers use exactly this. Keep it off on a family member's phone."))
                            .setNegativeButton(Lang.t("Keep it off"), (d, w) -> showProfile())
                            .setPositiveButton(Lang.t("Turn on"), (d, w) -> {
                                if (Profile.phoneHasLock(this)) confirmWithLock(REQ_OUTSIDE_ON);
                                else onActivityResult(REQ_OUTSIDE_ON, RESULT_OK, null);
                            })
                            .setCancelable(false)
                            .show();
                }));
        pr.addView(switchRow(Lang.t("Help improve Kindesk"),
                Lang.t("Sends only numbers: minutes used and which tools were used. Never names, codes, screens or messages."),
                Usage.sharing(this), on -> Usage.setSharing(this, on)));
        int pc = PhoneCheck.problems(this);
        pr.addView(profileRow(Lang.t("Phone check") + (pc == 0 ? " \u2705" : " \u26A0 " + pc), v -> showReady()));
        pr.addView(profileRow(Lang.t("Kindesk Tools"), v -> showTools()));
        pr.addView(profileRow(Lang.t("Kindesk Plans") + ": " + Lang.t(Plans.planName(Plans.plan(this))), v -> showPlans()));
        pr.addView(profileRow(Lang.t("How your data is kept safe"), v -> showDataSafety()));
        pr.addView(profileRow(Lang.t("Privacy policy"), v -> showPrivacy()));
        pr.addView(profileRow(Lang.t("Delete everything on this phone"), v -> askWipe()));
        body.addView(pr);

        body.addView(section(Lang.t("APP")));
        LinearLayout ap = group();
        ap.addView(profileRow(Lang.t("Language") + ": " + Lang.currentName(), v -> askLanguage()));
        if (!Updater.fromPlayStore(this)) {
            ap.addView(profileRow(Lang.t("Check for updates"), v -> Updater.checkSoon(this, true)));
        }
        body.addView(ap);
        body.addView(Ui.centered(this, "Kindesk " + version(), 12, 0xFF8A86A3, false), Ui.wide(this, 18));

        scroll.addView(col);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        page.addView(bottomNav("profile"));
        frame.addView(page);
    }

    private TextView section(String t) {
        TextView v = Ui.text(this, t, 12, Ui.MUTED, true);
        v.setPadding(dp(6), dp(20), 0, dp(8));
        return v;
    }

    private LinearLayout group() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable lg = round(WHITE, 20);
        lg.setStroke(dp(1), LINE);
        g.setBackground(lg);
        return g;
    }

    interface OnSwitch {
        void changed(boolean on);
    }

    private View switchRow(String title, String sub, boolean on, OnSwitch change) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(18), dp(14), dp(14), dp(14));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(Ui.text(this, title, 16, Ui.INK, false));
        t.addView(Ui.text(this, sub, 12, Ui.MUTED, false));
        r.addView(t, weight());
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, v) -> change.changed(v));
        r.addView(sw);
        return r;
    }

    /** The person's photo in a circle, or their first letter. */
    private View profileAvatar(int sizeDp, int textSp, int bg, int fg, boolean ring) {
        android.graphics.Bitmap b = Profile.circlePhoto(this, dp(sizeDp));
        if (b != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(b);
            if (ring) {
                GradientDrawable g = oval(0x00000000);
                g.setStroke(dp(2), 0x99FFFFFF);
                iv.setBackground(g);
                iv.setPadding(dp(2), dp(2), dp(2), dp(2));
            }
            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
            return iv;
        }
        TextView t = avatar(initialOf(savedName()), bg, fg, sizeDp, textSp);
        if (ring) {
            GradientDrawable g = oval(bg);
            g.setStroke(dp(2), 0x99FFFFFF);
            t.setBackground(g);
        }
        return t;
    }

    private void askPhoto() {
        List<String> items = new ArrayList<>();
        items.add(Lang.t("Choose a photo"));
        if (Profile.hasPhoto(this)) items.add(Lang.t("Remove photo"));
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Profile photo"))
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == 0) {
                        Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                        pick.setType("image/*");
                        pick.addCategory(Intent.CATEGORY_OPENABLE);
                        try {
                            startActivityForResult(Intent.createChooser(pick, Lang.t("Choose a photo")), REQ_PHOTO);
                        } catch (RuntimeException e) {
                            Toast.makeText(this, Lang.t("No photo app found."), Toast.LENGTH_LONG).show();
                        }
                    } else {
                        Profile.removePhoto(this);
                        showProfile();
                    }
                })
                .show();
    }

    private void editProfile() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText n = Ui.input(this, Lang.t("Your name"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        n.setText(savedName());
        EditText ab = Ui.input(this, Lang.t("About me, e.g. Helping my parents with tech"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        ab.setText(Profile.about(this));
        box.addView(Ui.text(this, Lang.t("Your name"), 13, Ui.MUTED, true));
        box.addView(n);
        box.addView(Ui.text(this, Lang.t("About me"), 13, Ui.MUTED, true), Ui.wide(this, 12));
        box.addView(ab);
        box.addView(Ui.text(this, Lang.t("Others see only your name in meetings. Your photo and About me stay on "
                + "this phone."), 12, Ui.MUTED, false), Ui.wide(this, 10));
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Edit profile"))
                .setView(padded(box))
                .setPositiveButton(Lang.t("Save"), (d, w) -> {
                    prefs().edit().putString("name", n.getText().toString().trim()).apply();
                    Profile.setAbout(this, ab.getText().toString());
                    showProfile();
                })
                .setNeutralButton(Lang.t("Change photo"), (d, w) -> askPhoto())
                .setNegativeButton(Lang.t("Cancel"), null)
                .show();
    }

    private void showDataSafety() {
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("How your data is kept safe"))
                .setMessage(Lang.t("• Your photo, About me and circle stay only on this phone, in Kindesk's private "
                        + "storage. No other app can read them.\n"
                        + "• Meetings and screens are locked with the meeting code. The Kindesk server only passes "
                        + "locked data along and cannot see it. Nothing is recorded unless the host records on "
                        + "their own device.\n"
                        + "• If you sign in, your schedule and history are locked with your password before they "
                        + "leave this phone. Kindesk cannot read them.\n"
                        + "• Nobody can control this phone unless you tap Allow, and banking, UPI and password "
                        + "screens are always hidden.\n"
                        + "• Kindesk data is not included in phone backups.\n"
                        + "• You can delete everything on this phone, or delete your account, at any time."))
                .setPositiveButton(Lang.t("OK"), null)
                .show();
    }

    private void askWipe() {
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Delete everything on this phone?"))
                .setMessage(Lang.t("This removes your profile, photo, circle, scheduled meetings, history and "
                        + "sign-in from this phone. It cannot be undone. (Your online account stays; delete it from "
                        + "Account and sync.)"))
                .setPositiveButton(Lang.t("Delete everything"), (d, w) -> {
                    Profile.wipeAll(this);
                    Toast.makeText(this, Lang.t("Everything was deleted from this phone."), Toast.LENGTH_LONG).show();
                    finishAffinity();
                    System.exit(0);
                })
                .setNegativeButton(Lang.t("Cancel"), null)
                .show();
    }

    private void askUnlock() {
        frame.removeAllViews();
        Ui.fitSystemBars(this, Ui.VIOLET);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setBackgroundColor(Ui.VIOLET);
        FrameLayout logoBox = new FrameLayout(this);
        logoBox.setBackground(round(WHITE, 24));
        logoBox.setPadding(dp(8), dp(8), dp(8), dp(8));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_kindesk_full);
        logoBox.addView(logo, new FrameLayout.LayoutParams(dp(64), dp(64)));
        c.addView(logoBox);
        c.addView(Ui.centered(this, Lang.t("Kindesk is locked"), 22, WHITE, true), Ui.wide(this, 18));
        Button u = bigButton(Lang.t("Unlock"), WHITE, Ui.VIOLET);
        u.setOnClickListener(v -> confirmWithLock(REQ_UNLOCK));
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(dp(200), ViewGroup.LayoutParams.WRAP_CONTENT);
        ul.topMargin = dp(24);
        c.addView(u, ul);
        frame.addView(c);
        confirmWithLock(REQ_UNLOCK);
    }

    @SuppressWarnings("deprecation")
    private void confirmWithLock(int request) {
        android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        Intent i = km == null ? null : km.createConfirmDeviceCredentialIntent(Lang.t("Unlock Kindesk"),
                Lang.t("Use your fingerprint, PIN or pattern"));
        if (i == null) {
            onActivityResult(request, RESULT_OK, null);
            return;
        }
        startActivityForResult(i, request);
    }

    private static final int REQ_DOC = 47;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DOC) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                DocReader.explainUri(this, server(), data.getData());
            }
            return;
        }
        if (requestCode == REQ_PHOTO) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                if (!Profile.savePhoto(this, data.getData())) {
                    Toast.makeText(this, Lang.t("Could not use that photo."), Toast.LENGTH_LONG).show();
                }
            }
            showProfile();
        } else if (requestCode == REQ_UNLOCK) {
            if (resultCode == RESULT_OK) {
                unlocked = true;
                if (needsWelcome()) showAuth();
                else showHome();
            }
        } else if (requestCode == REQ_LOCK_ON) {
            Profile.setAppLock(this, resultCode == RESULT_OK);
            showProfile();
        } else if (requestCode == REQ_OUTSIDE_ON) {
            Profile.setOutsideControl(this, resultCode == RESULT_OK);
            showProfile();
        }
    }

    private View profileRow(String label, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(18), dp(16), dp(16), dp(16));
        r.addView(Ui.text(this, label, 16, Ui.INK, false), weight());
        if (click != null) {
            r.addView(Ui.text(this, "›", 20, HINT, false));
            r.setClickable(true);
            r.setOnClickListener(click);
        }
        return r;
    }

    private void signOutOrIn(Account acc) {
        if (acc == null) {
            prefs().edit().putBoolean("guest", false).apply();
            signUpMode = false;
            showAuth();
            return;
        }
        busy = true;
        Thread t = new Thread(() -> {
            acc.signOut();
            runOnUiThread(() -> {
                busy = false;
                prefs().edit().putBoolean("guest", false).apply();
                signUpMode = false;
                showAuth();
            });
        }, "kindesk-signout");
        t.setDaemon(true);
        t.start();
    }

    private void askName() {
        EditText e = Ui.input(this, Lang.t("Your name"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setText(savedName());
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Your name"))
                .setView(padded(e))
                .setPositiveButton(Lang.t("OK"), (d, w) -> {
                    prefs().edit().putString("name", e.getText().toString().trim()).apply();
                    showProfile();
                })
                .setNegativeButton(Lang.t("Not now"), null)
                .show();
    }

    private void askLanguage() {
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Language"))
                .setItems(Lang.NAMES, (d, which) -> {
                    Lang.set(this, Lang.CODES[which]);
                    Object tag = frame.getTag();
                    if ("auth".equals(tag)) showAuth();
                    else if ("profile".equals(tag)) showProfile();
                    else if ("circle".equals(tag)) showCircle();
                    else showHome();
                })
                .show();
    }

    private void showPrivacy() {
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Privacy policy"))
                .setMessage(Privacy.SHORT + "\n\n" + Privacy.TEXT)
                .setPositiveButton(Lang.t("OK"), null)
                .show();
    }

    private void share(String title, String text) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, title));
    }

    // =================================================================== building blocks

    private View bottomNav(String on) {
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(WHITE);
        nav.setPadding(dp(8), dp(8), dp(8), dp(10));
        nav.setElevation(dp(8));
        nav.addView(navItem(Icon.HOME, Lang.t("Home"), "home".equals(on), v -> showHome()), weight());
        nav.addView(navItem(Icon.PEOPLE, Lang.t("Circle"), "circle".equals(on), v -> showCircle()), weight());
        nav.addView(navItem(Icon.VIDEO, Lang.t("Meetings"), false,
                v -> startActivity(new Intent(this, MeetingActivity.class))), weight());
        nav.addView(navItem(Icon.USER, Lang.t("Profile"), "profile".equals(on), v -> showProfile()), weight());
        return nav;
    }

    private View navItem(int icon, String label, boolean on, View.OnClickListener click) {
        LinearLayout it = new LinearLayout(this);
        it.setOrientation(LinearLayout.VERTICAL);
        it.setGravity(Gravity.CENTER_HORIZONTAL);
        int color = on ? Ui.VIOLET : 0xFF6F6A8C;
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(24), dp(24));
        ilp.gravity = Gravity.CENTER_HORIZONTAL;
        it.addView(new Icon(this, icon, color), ilp);
        TextView t = Ui.centered(this, label, 11, color, on);
        t.setPadding(0, dp(3), 0, 0);
        t.setMaxLines(1);
        it.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        it.setClickable(true);
        it.setContentDescription(label);
        it.setOnClickListener(click);
        return it;
    }

    private View circleChip(Circle.Person p, boolean on) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView a = avatar(p.initial(), p.bg(), p.fg(), 56, 22);
        if (on) {
            GradientDrawable g = oval(p.bg());
            g.setStroke(dp(3), WHITE);
            a.setBackground(g);
        }
        c.addView(a);
        TextView n = Ui.centered(this, p.name, 12, WHITE, on);
        n.setMaxLines(1);
        n.setMaxWidth(dp(70));
        n.setPadding(0, dp(5), 0, 0);
        c.addView(n);
        c.setClickable(true);
        c.setContentDescription(p.name);
        c.setOnClickListener(v -> {
            selectedCode = p.code;
            showHome();
        });
        c.setOnLongClickListener(v -> {
            personMenu(p);
            return true;
        });
        return c;
    }

    private View addChip() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView a = Ui.centered(this, "+", 24, WHITE, false);
        GradientDrawable g = oval(0x26FFFFFF);
        g.setStroke(dp(2), 0xB3FFFFFF, dp(5), dp(4));
        a.setBackground(g);
        c.addView(a, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView n = Ui.centered(this, Lang.t("Add"), 12, WHITE, false);
        n.setPadding(0, dp(5), 0, 0);
        c.addView(n);
        c.setClickable(true);
        c.setContentDescription(Lang.t("Add someone"));
        c.setOnClickListener(v -> askAdd());
        return c;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(70), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        return lp;
    }

    private TextView avatar(String letter, int bg, int fg, int sizeDp, int textSp) {
        TextView a = Ui.centered(this, letter, textSp, fg, true);
        a.setBackground(oval(bg));
        a.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return a;
    }

    private static String initialOf(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) return "K";
        return n.substring(0, n.offsetByCodePoints(0, 1)).toUpperCase();
    }

    private View tile(int icon, int fg, int bg, String label, View.OnClickListener click) {
        LinearLayout t = new LinearLayout(this);
        t.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = round(WHITE, 18);
        g.setStroke(dp(1), LINE);
        t.setBackground(g);
        t.setPadding(dp(12), dp(12), dp(10), dp(12));
        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(round(bg, 12));
        ic.addView(new Icon(this, icon, fg), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        t.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView l = Ui.text(this, label, 14, Ui.INK, true);
        l.setPadding(dp(10), 0, 0, 0);
        t.addView(l, weight());
        t.setClickable(true);
        t.setOnClickListener(click);
        return t;
    }

    private LinearLayout.LayoutParams half(boolean left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if (left) lp.rightMargin = dp(5);
        else lp.leftMargin = dp(5);
        return lp;
    }

    private Button bigButton(String label, int bg, int fg) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTextColor(fg);
        b.setBackground(round(bg, 16));
        b.setPadding(dp(12), dp(13), dp(12), dp(13));
        b.setMaxLines(1);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return b;
    }

    private TextView languageChip() {
        TextView chip = Ui.text(this, Lang.currentName() + "  ▾", 13, WHITE, true);
        chip.setBackground(round(0x33FFFFFF, 18));
        chip.setPadding(dp(14), dp(7), dp(14), dp(7));
        chip.setContentDescription(Lang.t("Language"));
        chip.setOnClickListener(v -> askLanguage());
        return chip;
    }

    private EditText box(LinearLayout parent, String hint, int type, int topDp) {
        EditText e = Ui.input(this, hint, type);
        e.setHintTextColor(HINT);
        GradientDrawable g = round(WHITE, 14);
        g.setStroke(dp(1), LINE);
        e.setBackground(g);
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        parent.addView(e, Ui.wide(this, topDp));
        return e;
    }

    private EditText passwordBox(LinearLayout parent, String hint) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = round(WHITE, 14);
        g.setStroke(dp(1), LINE);
        row.setBackground(g);
        int hidden = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        EditText e = Ui.input(this, hint, hidden);
        e.setHintTextColor(HINT);
        e.setBackground(null);
        e.setPadding(dp(16), dp(14), dp(8), dp(14));
        row.addView(e, weight());
        TextView show = Ui.text(this, Lang.t("Show"), 13, Ui.VIOLET, true);
        show.setPadding(dp(10), dp(14), dp(16), dp(14));
        show.setOnClickListener(v -> {
            boolean isHidden = (e.getInputType() & InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0;
            e.setInputType(isHidden ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : hidden);
            e.setSelection(e.getText().length());
            show.setText(isHidden ? Lang.t("Hide") : Lang.t("Show"));
        });
        row.addView(show);
        parent.addView(row, Ui.wide(this, 10));
        return e;
    }

    private View padded(View v) {
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(22), dp(8), dp(22), 0);
        box.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private GradientDrawable bottomRounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        float r = dp(radiusDp);
        g.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        return g;
    }

    private static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1.0";
        }
    }

    /** The welcome picture: you in the middle, your people around you on two rings. */
    static final class OrbitView extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String[] names;

        OrbitView(Context c, String[] names) {
            super(c);
            this.names = names;
            ring.setStyle(Paint.Style.STROKE);
            ring.setColor(0x38FFFFFF);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(Typeface.DEFAULT_BOLD);
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float cx = getWidth() / 2f;
            float cy = getHeight() * 0.55f;
            ring.setStrokeWidth(1.5f * d);
            c.drawCircle(cx, cy, 120 * d, ring);
            c.drawCircle(cx, cy, 70 * d, ring);
            person(c, cx, cy, 38 * d, 0xFFFFFFFF, Ui.VIOLET, Lang.t("You"), null, 17 * d, d);
            float[][] at = {{-110, -55}, {100, -48}, {80, 80}};
            float[] size = {27, 26, 23};
            for (int i = 0; i < 3; i++) {
                int[] col = Circle.COLORS[i];
                String n = names[i];
                String letter = n.isEmpty() ? "?" : n.substring(0, n.offsetByCodePoints(0, 1)).toUpperCase();
                person(c, cx + at[i][0] * d, cy + at[i][1] * d, size[i] * d, col[0], col[1], letter, n, 19 * d, d);
            }
            // the "add" dot
            Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
            dash.setStyle(Paint.Style.STROKE);
            dash.setStrokeWidth(2 * d);
            dash.setColor(0xB3FFFFFF);
            dash.setPathEffect(new android.graphics.DashPathEffect(new float[]{5 * d, 4 * d}, 0));
            c.drawCircle(cx - 88 * d, cy + 84 * d, 21 * d, dash);
            text.setColor(0xFFFFFFFF);
            text.setTextSize(22 * d);
            c.drawText("+", cx - 88 * d, cy + 92 * d, text);
        }

        private void person(Canvas c, float x, float y, float r, int bg, int fg, String letter, String label,
                            float size, float d) {
            fill.setColor(0xFFFFFFFF);
            if (label != null) c.drawCircle(x, y, r + 3 * d, fill);
            fill.setColor(bg);
            c.drawCircle(x, y, r, fill);
            text.setColor(fg);
            text.setTextSize(size);
            c.drawText(letter, x, y + size * 0.36f, text);
            if (label != null) {
                text.setColor(0xFFFFFFFF);
                text.setTextSize(12 * d);
                c.drawText(label, x, y + r + 18 * d, text);
            }
        }
    }
}
