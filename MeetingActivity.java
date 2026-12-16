package app.kindesk;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Kindesk Meetings on the phone: host or join a room, see everyone's screens in a grid,
 * talk, share this phone's screen, and tap-to-click on computers that allowed control.
 */
public class MeetingActivity extends Activity implements MeetingSession.Ui {

    private static final int REQUEST_CAPTURE = 51;
    private static final int REQUEST_MIC = 52;
    private static final int REQUEST_CAMERA = 54;

    private LinearLayout root;
    private final Map<Integer, ImageView> tileImages = new HashMap<>();
    private final Map<Integer, View> tileOverlays = new HashMap<>();
    private final Map<Integer, ImageView> tileCameras = new HashMap<>();
    private ImageView focusCamera;
    private Button cameraButton;
    private View focusOverlay;
    private ImageView focusImage;
    private TextView focusTitle;
    private Button focusControl;
    private TextView countView;
    private Button micButton;
    private Button shareButton;
    private int focusId = -1;
    private String shownPeopleKey = "";

    // Meeting extras (chat, participants, whiteboard, views)
    /** The open extra screen (MeetingExtras.CHAT, PEOPLE or BOARD), or null for the meeting itself. */
    String panel;
    boolean speakerView;
    int chatTarget = -1;
    String chatDraft = "";
    EditText chatInput;
    MeetingExtras.BoardView boardView;
    int boardColor;
    private Button moreButton;
    private TextView captionView;
    private final Runnable captionFade = this::renderCaptions;

    /** In breakout rooms I only see the people in my own room. */
    /** Tiles drawn at once; more would make a phone slow in a big meeting. */
    static final int MAX_TILES = 24;

    private static int tileScore(MeetingSession s, Room.Person p) {
        return (p.sharing ? 8 : 0) + (p.cameraOn ? 4 : 0) + (p.host ? 2 : 0) + (p.id == s.myId ? 1 : 0);
    }

    static java.util.List<Room.Person> visiblePeople(MeetingSession s) {
        if (s.roomCount() == 0) return s.people;
        java.util.List<Room.Person> out = new java.util.ArrayList<>();
        for (Room.Person p : s.people) {
            if (p.room == s.myRoom) out.add(p);
        }
        return out;
    }
    private int lastPollShown = -1;

    LinearLayout rootLayout() {
        return root;
    }

    void openPanel(String name) {
        MeetingSession s = MeetingSession.current;
        if (s == null) return;
        panel = name;
        chatInput = null;
        boardView = null;
        if (MeetingExtras.CHAT.equals(name)) MeetingExtras.showChat(this, s);
        else if (MeetingExtras.PEOPLE.equals(name)) MeetingExtras.showPeople(this, s);
        else if (MeetingExtras.BOARD.equals(name)) MeetingExtras.showBoard(this, s);
    }

    void closePanel() {
        keepChatDraft();
        panel = null;
        chatInput = null;
        boardView = null;
        showMeeting();
    }

    void keepChatDraft() {
        if (chatInput != null) chatDraft = chatInput.getText().toString();
    }

    void toggleView() {
        speakerView = !speakerView;
        focusId = -1;
        showMeeting();
    }

    void shareInviteNow() {
        MeetingSession s = MeetingSession.current;
        if (s != null) shareInvite(s);
    }

    /** Opens and hosts a scheduled meeting with its fixed code. */
    static final String EXTRA_START_CODE = "start_code";
    /** Opens and joins a meeting with this code. */
    static final String EXTRA_JOIN_CODE = "join_code";
    /** "Get help": share this phone with a helper who can control it after Allow. */
    static final String EXTRA_GET_HELP = "get_help";
    /** Shown after the owner stopped someone's control: was that person genuine? */
    static final String EXTRA_AFTER_CONTROL = "after_control";
    static final String EXTRA_AFTER_CONTROL_ID = "after_control_id";
    private boolean pendingGetHelp;
    /** "Share my screen" from the home screen: show this phone to someone else (works on any network). */
    static final String EXTRA_SHARE_SCREEN = "share_screen";
    /** "View another phone" from the home screen: type the other phone's code and watch it. */
    static final String EXTRA_VIEW_PHONE = "view_phone";
    private boolean pendingShareScreen;
    private boolean pendingViewPhone;
    /** From the family circle: get help from (or help) one saved person, using the code you both keep. */
    static final String EXTRA_HELP_CODE = "help_code";
    static final String EXTRA_HELP_WITH = "help_with";
    static final String EXTRA_VIEW_CODE = "view_code";
    /** "New meeting" on the home screen: start one straight away and offer the invite. */
    static final String EXTRA_NEW_MEETING = "new_meeting";
    private String pendingHelpCode;
    private String pendingHelpWith;
    private String pendingViewCode;
    private boolean pendingNew;
    /** After joining to watch a phone: open its screen big as soon as it appears. */
    private boolean autoFocusShared;

    /** Code and server from a tapped invite link, waiting to be joined. */
    private String pendingCode;
    /** Code of a scheduled meeting to host, waiting for a name. */
    private String pendingStart;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Lang.init(this);
        // Screens of other people are private: block screenshots of this page.
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        setContentView(root);
        Ui.fitSystemBars(this, Ui.INK);
        readInviteLink(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        readInviteLink(intent);
        if (MeetingSession.current == null) {
            showSetup();
            return;
        }
        // Another home-screen module was tapped while a session is running: do not just
        // show the old screen again, ask to leave it so the new module can start.
        if (pendingGetHelp || pendingShareScreen || pendingViewPhone || pendingViewCode != null || pendingNew) {
            MeetingSession s = MeetingSession.current;
            s.ui = this;
            new AlertDialog.Builder(this)
                    .setTitle(Lang.t("You are already in a session"))
                    .setMessage(Lang.t("Leave the current session to open this?"))
                    .setPositiveButton(Lang.t("Leave and open"), (d, w) -> {
                        s.ui = null;
                        s.leave();
                        focusId = -1;
                        panel = null;
                        showSetup();
                    })
                    .setNegativeButton(Lang.t("Stay"), (d, w) -> {
                        pendingGetHelp = false;
                        pendingShareScreen = false;
                        pendingViewPhone = false;
                        pendingViewCode = null;
                        pendingNew = false;
                        pendingHelpCode = null;
                        showMeeting();
                    })
                    .setCancelable(false)
                    .show();
        } else {
            showMeeting();
        }
    }

    /** A tapped invite link (kindesk://join?code=…&server=…) fills in the code and the server. */
    private void readInviteLink(Intent intent) {
        if (intent == null) return;
        String start = intent.getStringExtra(EXTRA_START_CODE);
        String join = intent.getStringExtra(EXTRA_JOIN_CODE);
        intent.removeExtra(EXTRA_START_CODE);
        intent.removeExtra(EXTRA_JOIN_CODE);
        if (start != null) pendingStart = Room.findCode(start);
        if (intent.getBooleanExtra(EXTRA_SHARE_SCREEN, false)) {
            pendingShareScreen = true;
            intent.removeExtra(EXTRA_SHARE_SCREEN);
        }
        if (intent.getBooleanExtra(EXTRA_VIEW_PHONE, false)) {
            pendingViewPhone = true;
            intent.removeExtra(EXTRA_VIEW_PHONE);
        }
        if (intent.getBooleanExtra(EXTRA_GET_HELP, false)) {
            pendingGetHelp = true;
            intent.removeExtra(EXTRA_GET_HELP);
        }
        String helpCode = intent.getStringExtra(EXTRA_HELP_CODE);
        if (helpCode != null) {
            pendingGetHelp = true;
            pendingHelpCode = Room.findCode(helpCode);
            pendingHelpWith = intent.getStringExtra(EXTRA_HELP_WITH);
            intent.removeExtra(EXTRA_HELP_CODE);
            intent.removeExtra(EXTRA_HELP_WITH);
        }
        String viewCode = intent.getStringExtra(EXTRA_VIEW_CODE);
        if (viewCode != null) {
            pendingViewCode = viewCode;
            intent.removeExtra(EXTRA_VIEW_CODE);
        }
        if (intent.getBooleanExtra(EXTRA_NEW_MEETING, false)) {
            pendingNew = true;
            intent.removeExtra(EXTRA_NEW_MEETING);
        }
        String after = intent.getStringExtra(EXTRA_AFTER_CONTROL);
        if (after != null) {
            int id = intent.getIntExtra(EXTRA_AFTER_CONTROL_ID, -1);
            intent.removeExtra(EXTRA_AFTER_CONTROL);
            root.post(() -> askAfterControl(id, after));
        }
        if (join != null) pendingCode = Room.findCode(join);
        if (intent.getData() == null) return;
        String link = intent.getData().toString();
        String code = Room.findCode(link);
        String server = Room.findServer(link);
        if (server != null) saveServer(server);
        if (code != null) pendingCode = code;
    }

    @Override
    protected void onStart() {
        super.onStart();
        MeetingSession s = MeetingSession.current;
        if (s != null) {
            s.ui = this;
            showMeeting();
        } else {
            showSetup();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        MeetingSession s = MeetingSession.current;
        if (s != null && s.ui == this) s.ui = null;
    }

    @Override
    public void onBackPressed() {
        if (panel != null) {
            closePanel();
            return;
        }
        if (focusId >= 0) {
            focusId = -1;
            showMeeting();
            return;
        }
        super.onBackPressed(); // the meeting keeps running; reopen it from the home screen
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("kindesk", MODE_PRIVATE);
    }

    private String savedServer() {
        String s = prefs().getString("server", "");
        return s == null || s.trim().isEmpty() ? Room.DEFAULT_SERVER : s;
    }

    private void saveServer(String server) {
        SharedPreferences.Editor e = prefs().edit();
        e.putString("server", server == null ? "" : server.trim());
        e.apply();
    }

    private String savedName() {
        String n = prefs().getString("name", "");
        return n == null ? "" : n;
    }

    private void saveName(String name) {
        SharedPreferences.Editor e = prefs().edit();
        e.putString("name", name == null ? "" : name.trim());
        e.apply();
    }

    // ------------------------------------------------------------------ setup (not in a meeting)

    private void showSetup() {
        root.removeAllViews();
        root.setBackgroundColor(Ui.PAPER);
        Ui.fitSystemBars(this, Ui.VIOLET);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.PAPER);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(Ui.header(this, Lang.t("Meetings"), Lang.t("Works on mobile data or any Wi-Fi. "
                + "Just share the link or the code.")));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 18);
        col.setPadding(p, p, p, p);
        page.addView(col);

        LinearLayout nameBox = Ui.box(this);
        nameBox.addView(Ui.text(this, Lang.t("Your name"), 13, Ui.MUTED, true));
        EditText name = Ui.boxed(Ui.input(this, Lang.t("Your name"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS));
        name.setText(savedName());
        nameBox.addView(name, Ui.wide(this, 8));
        col.addView(nameBox);

        LinearLayout startBox = Ui.box(this);
        startBox.addView(Ui.text(this, Lang.t("Start a meeting"), 18, Ui.INK, true));
        startBox.addView(Ui.text(this, Lang.t("Up to 300 people. You get a link to send on WhatsApp."), 13,
                Ui.MUTED, false), Ui.wide(this, 2));
        Button create = Ui.button(this, Lang.t("Create meeting"), true);
        create.setOnClickListener(v -> {
            saveName(name.getText().toString());
            try {
                MeetingSession s = MeetingSession.host(this, name.getText().toString(), savedServer());
                s.ui = this;
                showMeeting();
                shareInvite(s); // offer to send the link right away
            } catch (IOException e) {
                Toast.makeText(this, "Could not start a meeting on this phone.", Toast.LENGTH_LONG).show();
            }
        });
        startBox.addView(create, Ui.wide(this, 14));
        col.addView(startBox, Ui.wide(this, 12));

        LinearLayout joinBox = Ui.box(this);
        joinBox.addView(Ui.text(this, Lang.t("Join a meeting"), 18, Ui.INK, true));
        EditText code = Ui.boxed(Ui.input(this, Lang.t("Paste the link or type the code"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        if (pendingCode != null) code.setText(pendingCode);
        joinBox.addView(code, Ui.wide(this, 10));
        Button join = Ui.button(this, Lang.t("Join meeting"), false);
        join.setOnClickListener(v -> joinFrom(name.getText().toString(), code.getText().toString()));
        joinBox.addView(join, Ui.wide(this, 10));
        col.addView(joinBox, Ui.wide(this, 12));

        LinearLayout safe = new LinearLayout(this);
        safe.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable sb = new android.graphics.drawable.GradientDrawable();
        sb.setColor(0xFFE8FAF8);
        sb.setCornerRadius(Ui.dp(this, 18));
        safe.setBackground(sb);
        safe.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        safe.addView(Ui.text(this, Lang.t("Private by design"), 15, 0xFF0B5F55, true));
        safe.addView(Ui.text(this, "Screens, cameras and voices are locked with the meeting code. The Kindesk "
                + "server only passes along locked data and never sees the code. Nothing is saved.", 13,
                0xFF2B5751, false), Ui.wide(this, 2));
        col.addView(safe, Ui.wide(this, 16));

        TextView settings = Ui.centered(this, Lang.t("Settings"), 14, Ui.VIOLET, true);
        settings.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 8));
        settings.setOnClickListener(v -> showSettings());
        col.addView(settings, Ui.wide(this, 4));

        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // "Get help" or "Share my screen" from the home screen (no name typed yet: the phone's model is used).
        if (pendingGetHelp) {
            pendingGetHelp = false;
            String hc = pendingHelpCode;
            String hw = pendingHelpWith;
            pendingHelpCode = null;
            pendingHelpWith = null;
            startGetHelp(nameOrPhone(), hc, hw);
            return;
        }
        if (pendingViewCode != null) {
            String vc = pendingViewCode;
            pendingViewCode = null;
            autoFocusShared = true;
            joinFrom(nameOrPhone(), vc);
            return;
        }
        if (pendingNew) {
            pendingNew = false;
            try {
                MeetingSession s = MeetingSession.host(this, nameOrPhone(), savedServer());
                s.ui = this;
                showMeeting();
                shareInvite(s);
            } catch (IOException e) {
                Toast.makeText(this, "Could not start a meeting on this phone.", Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (pendingShareScreen) {
            pendingShareScreen = false;
            startShareScreen(nameOrPhone());
            return;
        }
        if (pendingViewPhone) {
            pendingViewPhone = false;
            askCodeToView();
        }
        // Opened from a scheduled meeting: host it straight away if we already know the name.
        if (pendingStart != null) {
            if (savedName().isEmpty()) {
                Toast.makeText(this, "Type your name, then open the meeting again from Schedule.", Toast.LENGTH_LONG).show();
            } else {
                String c = pendingStart;
                pendingStart = null;
                startScheduled(savedName(), c);
                return;
            }
        }
        // Opened from an invite link: join straight away if we already know the name.
        if (pendingCode != null && !savedName().isEmpty()) {
            String c = pendingCode;
            pendingCode = null;
            joinFrom(savedName(), c);
        }
    }

    private String nameOrPhone() {
        String n = savedName();
        if (!n.trim().isEmpty()) return n;
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        return model.isEmpty() ? "Phone" : model;
    }

    /** Shows this phone's screen to someone on any network: they type the code shown here. */
    private void startShareScreen(String name) {
        if (MeetingSession.current != null) {
            showMeeting();
            return;
        }
        try {
            MeetingSession s = MeetingSession.host(this, name, savedServer(), null);
            s.mode = "Sharing my screen";
            s.ui = this;
            showMeeting();
            toggleShare(); // Android asks once: "Start now"
            new AlertDialog.Builder(this)
                    .setTitle(Lang.t("Share this code"))
                    .setMessage(s.code + "\n\n" + Lang.t("On the other phone: open Kindesk, tap View another phone and type "
                            + "this code. Works on mobile data or any Wi-Fi."))
                    .setPositiveButton(Lang.t("OK"), null)
                    .setNeutralButton(Lang.t("Send link"), (d, w) -> shareInvite(s))
                    .show();
        } catch (IOException e) {
            Toast.makeText(this, "Could not start on this phone.", Toast.LENGTH_LONG).show();
        }
    }

    /** Asks for the other phone's code, joins over the internet and opens its screen big. */
    private void askCodeToView() {
        EditText code = Ui.input(this, Lang.t("Paste the link or type the code"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("View another phone"))
                .setMessage(Lang.t("Type the code shown on the other phone."))
                .setView(code)
                .setPositiveButton(Lang.t("Join meeting"), (d, w) -> {
                    autoFocusShared = true;
                    joinFrom(nameOrPhone(), code.getText().toString());
                })
                .setNegativeButton(Lang.t("Not now"), null)
                .show();
    }

    /** When watching a phone: open the first shared screen big as soon as it arrives. */
    private void maybeAutoFocus(MeetingSession s) {
        if (!autoFocusShared || focusId >= 0 || panel != null) return;
        for (Room.Person p : s.people) {
            if (p.id != s.myId && p.sharing) {
                autoFocusShared = false;
                showFocus(p.id);
                return;
            }
        }
    }

    // ------------------------------------------------------------------ remote help: being helped

    /** Starts sharing this phone with a helper. The helper can control it only after Allow. */
    private void startGetHelp(String name) {
        startGetHelp(name, null, null);
    }

    /** Shares this phone for help. With a circle code, the saved person can join without being told a code. */
    private void startGetHelp(String name, String circleCode, String helper) {
        if (MeetingSession.current != null) {
            showMeeting();
            return;
        }
        if (!RemoteControlService.isOn(this)) {
            needControlSetup(null);
            return;
        }
        try {
            MeetingSession s = MeetingSession.host(this, name, savedServer(), circleCode);
            s.mode = "Getting help";
            s.ui = this;
            showMeeting();
            toggleShare(); // Android asks once: "Start now"
            if (circleCode != null && helper != null) {
                new AlertDialog.Builder(this)
                        .setTitle(Lang.t("Waiting for {name}", helper))
                        .setMessage(Lang.t("{name} opens Kindesk, taps you in their circle and taps Help. "
                                + "When they ask to control your phone, you tap Allow.", helper))
                        .setPositiveButton(Lang.t("OK"), null)
                        .setNeutralButton(Lang.t("Send a reminder"), (d, w) -> {
                            Intent send = new Intent(Intent.ACTION_SEND);
                            send.setType("text/plain");
                            send.putExtra(Intent.EXTRA_TEXT, name + ": I need help with my phone. Open Kindesk, tap "
                                    + name + " in your circle and tap Help.");
                            startActivity(Intent.createChooser(send, Lang.t("Send a reminder")));
                        })
                        .show();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle(Lang.t("Read this code to your helper"))
                    .setMessage(s.code + "\n\n" + Lang.t("They open Kindesk, tap Join and type it. When they ask to control your "
                            + "phone, you will see their name and can tap Allow.\n\nOnly give this code to family or "
                            + "someone you know well. A bank, police or company will never ask for it."))
                    .setPositiveButton(Lang.t("OK"), null)
                    .setNeutralButton(Lang.t("Send link"), (d, w) -> shareInvite(s))
                    .show();
        } catch (IOException e) {
            Toast.makeText(this, "Could not start on this phone.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void needControlSetup(String name) {
        runOnUiThread(() -> new AlertDialog.Builder(this)
                .setTitle(Lang.t("Switch on remote help (one time)"))
                .setMessage((name != null ? Lang.t("{name} wants to help by controlling this phone.", name) + "\n\n" : "")
                        + Lang.t("Android needs one switch so a helper can tap and type for you:\n\n1. Tap Open settings.\n"
                        + "2. Tap Installed apps (or Downloaded apps).\n3. Tap Kindesk remote help and switch it on.\n"
                        + "4. Come back to Kindesk.\n\nYour helper can still only control the phone after you tap Allow each "
                        + "time, and banking, UPI and password screens stay hidden from them."))
                .setPositiveButton(Lang.t("Open settings"), (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (RuntimeException e) {
                        Toast.makeText(this, "Open Settings → Accessibility → Kindesk remote help.", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(Lang.t("Not now"), null)
                .show());
    }

    @Override
    public void askAllowControl(int fromId, String name) {
        runOnUiThread(() -> {
            MeetingSession s = MeetingSession.current;
            if (s == null) return;
            AlertDialog d = new AlertDialog.Builder(this)
                    .setTitle(Lang.t("{name} wants to control this phone", name))
                    .setMessage(Lang.t("If you allow, {name} can see your screen and tap, swipe and type on it. A red bar with Stop "
                            + "stays on top while they help.\n\n\u26A0 Never allow someone who called you saying they are "
                            + "from a bank, police, a courier, a phone company or the government. That is a scam.\n\n"
                            + "Banking, UPI and password screens stay hidden from them.", name))
                    .setNegativeButton(Lang.t("Don't allow"), (x, w) -> s.refuseControl(fromId))
                    .setPositiveButton(Lang.t("Allow"), (x, w) -> s.allowControl(fromId))
                    .setCancelable(false)
                    .show();
            // A short wait before Allow works, so nobody is rushed into it.
            Button allow = d.getButton(AlertDialog.BUTTON_POSITIVE);
            if (allow != null) {
                allow.setEnabled(false);
                allow.setText(Lang.t("Allow") + " (3)");
                for (int i = 1; i <= 3; i++) {
                    final int left = 3 - i;
                    allow.postDelayed(() -> {
                        allow.setText(left == 0 ? Lang.t("Allow") : Lang.t("Allow") + " (" + left + ")");
                        if (left == 0) allow.setEnabled(true);
                    }, i * 1000L);
                }
            }
        });
    }

    /** After the owner stopped control: was that person genuine? */
    private void askAfterControl(int id, String name) {
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Control stopped"))
                .setMessage(Lang.t("Was {name} someone you know?\n\nIf they said they were from a bank, police, a courier or a "
                        + "company, it is likely a scam. Report it and call the cyber fraud helpline 1930 or visit "
                        + "cybercrime.gov.in. If money was taken, call your bank at once.", name))
                .setPositiveButton(Lang.t("Yes, all fine"), null)
                .setNegativeButton(Lang.t("Report and remove"), (d, w) -> {
                    MeetingSession s = MeetingSession.current;
                    if (s != null) s.reportHelper(id, name);
                    Toast.makeText(this, Lang.t("Removed. Call 1930 to report cyber fraud."), Toast.LENGTH_LONG).show();
                })
                .show();
    }

    /** Hosts a scheduled meeting with its fixed code, so the link sent earlier works. */
    private void startScheduled(String name, String code) {
        if (MeetingSession.current != null) {
            showMeeting();
            return;
        }
        try {
            MeetingSession s = MeetingSession.host(this, name, savedServer(), code);
            s.ui = this;
            showMeeting();
        } catch (IOException e) {
            Toast.makeText(this, "Could not start the meeting on this phone.", Toast.LENGTH_LONG).show();
        }
    }

    private void joinFrom(String name, String text) {
        String c = Room.findCode(text);
        if (c == null) {
            Toast.makeText(this, "Paste the invite link or type the 10-character code.", Toast.LENGTH_LONG).show();
            return;
        }
        String linkServer = Room.findServer(text);
        if (linkServer != null) saveServer(linkServer);
        if (name.trim().isEmpty()) {
            pendingCode = c;
            Toast.makeText(this, "Type your name first.", Toast.LENGTH_LONG).show();
            showSetup();
            return;
        }
        saveName(name);
        pendingCode = null;
        Toast.makeText(this, "Joining… the first time can take up to a minute.", Toast.LENGTH_LONG).show();
        MeetingSession s = MeetingSession.join(this, name, null, c, savedServer());
        if (autoFocusShared) s.mode = "Viewing a phone";
        s.ui = this;
        showMeeting();
    }

    private void showSettings() {
        EditText server = Ui.input(this, Room.DEFAULT_SERVER,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        server.setText(savedServer());
        new AlertDialog.Builder(this)
                .setTitle("Kindesk server")
                .setMessage("Only change this if you run your own Kindesk server.")
                .setView(server)
                .setPositiveButton("Save", (d, w) -> saveServer(server.getText().toString()))
                .setNegativeButton("Use default", (d, w) -> saveServer(""))
                .show();
    }

    /** Opens the phone's share menu (WhatsApp, SMS, email…) with the meeting link. */
    private void shareInvite(MeetingSession s) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, Room.inviteText(savedServer(), s.code));
        startActivity(Intent.createChooser(send, "Send the meeting link"));
    }

    // ------------------------------------------------------------------ in a meeting

    private void showMeeting() {
        MeetingSession s = MeetingSession.current;
        if (s == null) {
            showSetup();
            return;
        }
        Ui.fitSystemBars(this, Ui.INK);
        if (panel != null) {
            openPanel(panel);
            return;
        }
        if (s.waiting && s.myId < 0) {
            showWaiting(s);
            return;
        }
        if (focusId >= 0 && s.person(focusId) != null) {
            showFocus(focusId);
            return;
        }
        focusId = -1;
        focusImage = null;
        focusOverlay = null;
        root.removeAllViews();
        root.setBackgroundColor(Ui.INK);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int pad = Ui.dp(this, 12);

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(pad, pad, pad, pad / 2);
        TextView title = Ui.text(this, s.mode.isEmpty() ? "Kindesk meeting" : s.mode, 20, Ui.PAPER, true);
        header.addView(title);
        countView = Ui.text(this, "", 13, 0xFFC9C5E8, false);
        header.addView(countView);
        if (s.recording() || s.roomCount() > 0 || s.webinar() || s.notesBeingTaken()) {
            String state = (s.recording() ? "\u25CF REC   " : "")
                    + (s.webinar() ? "WEBINAR   " : "")
                    + (s.notesBeingTaken() ? "NOTES   " : "")
                    + (s.roomCount() > 0 ? (s.myRoom == 0 ? "Main room" : "Breakout room " + s.myRoom) : "");
            header.addView(Ui.text(this, state.trim(), 13, s.recording() ? 0xFFFF6B6B : Ui.TEAL, true));
        }
        if (s.isHost) {
            TextView info = Ui.text(this, "Code: " + s.code + "\n" + Room.inviteLink(savedServer(), s.code)
                    + (s.internetStatus.isEmpty() ? "" : "\n" + s.internetStatus), 14, Ui.TEAL, true);
            info.setTextIsSelectable(true);
            header.addView(info, Ui.wide(this, 6));
            Button share = Ui.button(this, "Share meeting link", true);
            share.setOnClickListener(v -> shareInvite(s));
            header.addView(share, Ui.wide(this, 8));
        }
        root.addView(header);

        // Grid of everyone (the dashboard)
        ScrollView scroll = new ScrollView(this);
        LinearLayout gridCol = new LinearLayout(this);
        gridCol.setOrientation(LinearLayout.VERTICAL);
        gridCol.setPadding(pad, 0, pad, 0);
        tileImages.clear();
        tileOverlays.clear();
        tileCameras.clear();
        List<Room.Person> people = visiblePeople(s);
        if (speakerView && !people.isEmpty()) {
            buildSpeakerView(s, gridCol, people);
            people = java.util.Collections.emptyList();
        }
        int hidden = 0;
        if (people.size() > MAX_TILES) {
            // Big meeting: show the people who are sharing, on camera or the host first; the rest are in Participants.
            List<Room.Person> sorted = new java.util.ArrayList<>(people);
            sorted.sort((a, b) -> Integer.compare(tileScore(s, b), tileScore(s, a)));
            hidden = sorted.size() - MAX_TILES;
            people = sorted.subList(0, MAX_TILES);
        }
        LinearLayout row = null;
        for (int i = 0; i < people.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 190));
                rlp.topMargin = Ui.dp(this, 8);
                gridCol.addView(row, rlp);
            }
            Room.Person p = people.get(i);
            FrameLayout tile = tile(s, p, false);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i % 2 == 0) tlp.rightMargin = Ui.dp(this, 4);
            else tlp.leftMargin = Ui.dp(this, 4);
            row.addView(tile, tlp);
        }
        if (people.size() % 2 == 1 && row != null) {
            View spacer = new View(this);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            slp.leftMargin = Ui.dp(this, 4);
            row.addView(spacer, slp);
        }
        if (hidden > 0) {
            TextView more = Ui.centered(this, "+" + hidden + " more people · see Participants", 14, 0xFFC9C5E8, false);
            more.setOnClickListener(v -> openPanel(MeetingExtras.PEOPLE));
            gridCol.addView(more, Ui.wide(this, 12));
        }
        if (s.people.isEmpty()) {
            gridCol.addView(Ui.text(this, "Connecting…", 16, 0xFFC9C5E8, false), Ui.wide(this, 24));
        }
        scroll.addView(gridCol);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        captionView = Ui.text(this, "", 15, Ui.PAPER, false);
        captionView.setGravity(Gravity.CENTER);
        int cp = Ui.dp(this, 8);
        captionView.setPadding(cp, cp / 2, cp, cp / 2);
        captionView.setBackgroundColor(0xCC000000);
        root.addView(captionView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        renderCaptions();

        root.addView(bottomBar(s));
        shownPeopleKey = peopleKey(s);
        updateCount(s);
    }

    /** Speaker view: the person sharing or talking large on top, everyone else in a strip below. */
    private void buildSpeakerView(MeetingSession s, LinearLayout col, List<Room.Person> visible) {
        Room.Person main = null;
        for (Room.Person p : visible) {
            if (p.sharing && p.id != s.myId) {
                main = p;
                break;
            }
        }
        if (main == null) {
            for (Room.Person p : visible) {
                if (s.speaking.contains(p.id) && p.id != s.myId) {
                    main = p;
                    break;
                }
            }
        }
        if (main == null) {
            for (Room.Person p : visible) {
                if (p.id != s.myId) {
                    main = p;
                    break;
                }
            }
        }
        if (main == null) main = visible.get(0);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 320));
        blp.topMargin = Ui.dp(this, 8);
        col.addView(tile(s, main, false), blp);
        HorizontalScrollView strip = new HorizontalScrollView(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (Room.Person p : visible) {
            if (p.id == main.id) continue;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 150), Ui.dp(this, 110));
            lp.rightMargin = Ui.dp(this, 8);
            row.addView(tile(s, p, false), lp);
        }
        strip.addView(row);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 8);
        col.addView(strip, slp);
    }

    /** Shown while the host has not let this person in yet. */
    private void showWaiting(MeetingSession s) {
        root.removeAllViews();
        root.setBackgroundColor(Ui.INK);
        LinearLayout col = Ui.column(this);
        col.setBackgroundColor(Ui.INK);
        col.setGravity(Gravity.CENTER);
        col.addView(Ui.centered(this, "Please wait", 26, Ui.PAPER, true));
        col.addView(Ui.centered(this, "The host will let you into the meeting soon.", 16, 0xFFC9C5E8, false),
                Ui.wide(this, 10));
        Button leave = Ui.button(this, "Leave", false);
        leave.setOnClickListener(v -> {
            s.ui = null;
            s.leave();
            showSetup();
        });
        col.addView(leave, Ui.wide(this, 28));
        root.addView(col, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private FrameLayout tile(MeetingSession s, Room.Person p, boolean big) {
        FrameLayout tile = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(this, 16));
        bg.setColor(0xFF1D1942);
        if (s.controlling.contains(p.id)) bg.setStroke(Ui.dp(this, 3), Ui.VIOLET);
        else if (s.speaking.contains(p.id)) bg.setStroke(Ui.dp(this, 3), Ui.TEAL); // active speaker
        tile.setBackground(bg);

        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap b = s.screens.get(p.id);
        Bitmap cam = s.cameras.get(p.id);
        if (b == null) b = cam; // camera fills the tile when no screen is shared
        if (b != null) img.setImageBitmap(b);
        int ip = Ui.dp(this, 6);
        img.setPadding(ip, ip, ip, ip);
        tile.addView(img, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (big) focusImage = img;
        else tileImages.put(p.id, img);

        // Camera as a small picture in the corner when a screen is also shared.
        ImageView pip = new ImageView(this);
        pip.setScaleType(ImageView.ScaleType.FIT_CENTER);
        boolean both = s.screens.get(p.id) != null && cam != null;
        if (both) pip.setImageBitmap(cam);
        pip.setVisibility(both ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                Ui.dp(this, big ? 120 : 56), Ui.dp(this, big ? 160 : 74), Gravity.BOTTOM | Gravity.END);
        plp.rightMargin = Ui.dp(this, 8);
        plp.bottomMargin = Ui.dp(this, 30);
        tile.addView(pip, plp);
        if (big) focusCamera = pip;
        else tileCameras.put(p.id, pip);

        if (b == null) {
            TextView initials = Ui.text(this, p.sharing ? "Loading screen…"
                    : p.name + (p.id == s.myId ? " (you)" : "") + "\nNot sharing", 14, 0xFFC9C5E8, false);
            initials.setGravity(Gravity.CENTER);
            tile.addView(initials, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            if (big) focusOverlay = initials;
            else tileOverlays.put(p.id, initials);
        }

        String label = (p.hand ? "\u270B " : "") + p.name + (p.id == s.myId ? " (you)" : "")
                + (p.role().isEmpty() ? "" : " · " + p.role())
                + (Room.KIND_WINDOWS.equals(p.kind) ? " · PC" : " · Phone")
                + (p.micOn ? " · Mic on" : "")
                + (p.cameraOn ? " · Camera" : "")
                + (p.sharing ? " · LIVE" : "");
        TextView name = Ui.text(this, label, 12, Ui.PAPER, true);
        name.setBackgroundColor(0xCC14112E);
        int np = Ui.dp(this, 6);
        name.setPadding(np, np / 2, np, np / 2);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        nlp.leftMargin = np;
        nlp.bottomMargin = np;
        tile.addView(name, nlp);

        if (!big) tile.setOnClickListener(v -> showFocus(p.id));
        return tile;
    }

    private LinearLayout bottomBar(MeetingSession s) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        int pad = Ui.dp(this, 10);
        bar.setPadding(pad, pad, pad, pad);
        micButton = Ui.button(this, Lang.t(s.micOn ? "Mic on" : "Mic off"), s.micOn);
        micButton.setOnClickListener(v -> toggleMic());
        shareButton = Ui.button(this, Lang.t(s.sharing ? "Stop share" : "Share"), !s.sharing);
        shareButton.setOnClickListener(v -> toggleShare());
        cameraButton = Ui.button(this, Lang.t(s.cameraOn ? "Cam on" : "Camera"), !s.cameraOn);
        cameraButton.setOnClickListener(v -> toggleCamera());
        Button leave = Ui.button(this, Lang.t(s.isHost ? "End" : "Leave"), false);
        leave.setTextColor(0xFFD93A3A);
        leave.setOnClickListener(v -> confirmLeave());
        moreButton = Ui.button(this, moreLabel(s), false);
        moreButton.setOnClickListener(v -> MeetingExtras.showMore(this, s));
        bar.addView(micButton, weighted(0));
        bar.addView(cameraButton, weighted(4));
        bar.addView(shareButton, weighted(4));
        bar.addView(moreButton, weighted(4));
        bar.addView(leave, weighted(4));
        return bar;
    }

    private LinearLayout.LayoutParams weighted(int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Ui.dp(this, leftMarginDp);
        return lp;
    }

    private void showFocus(int id) {
        MeetingSession s = MeetingSession.current;
        if (s == null) return;
        Room.Person p = s.person(id);
        if (p == null) {
            focusId = -1;
            showMeeting();
            return;
        }
        focusId = id;
        focusOverlay = null;
        focusCamera = null;
        root.removeAllViews();
        root.setBackgroundColor(Ui.INK);
        int pad = Ui.dp(this, 10);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setPadding(pad, pad, pad, pad);
        Button back = Ui.button(this, Lang.t("All screens"), false);
        back.setOnClickListener(v -> {
            focusId = -1;
            showMeeting();
        });
        top.addView(back);
        focusTitle = Ui.text(this, p.name, 16, Ui.PAPER, true);
        focusTitle.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        tlp.leftMargin = pad;
        top.addView(focusTitle, tlp);
        focusControl = Ui.button(this, "", true);
        focusControl.setOnClickListener(v -> onControlPressed());
        top.addView(focusControl);
        root.addView(top);

        FrameLayout big = tile(s, p, true);
        big.setOnTouchListener((v, e) -> {
            onFocusTouch(e);
            return true;
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        blp.leftMargin = pad;
        blp.rightMargin = pad;
        root.addView(big, blp);
        phoneKeys = phoneKeysBar(id);
        root.addView(phoneKeys);
        root.addView(bottomBar(s));
        shownPeopleKey = peopleKey(s);
        updateFocusBar(s);
    }

    private void updateFocusBar(MeetingSession s) {
        if (focusId < 0 || focusControl == null) return;
        Room.Person p = s.person(focusId);
        if (p == null) return;
        boolean controllable = (Room.KIND_WINDOWS.equals(p.kind) || p.isPhone()) && p.id != s.myId;
        boolean inControl = s.controlling.contains(p.id);
        focusControl.setVisibility(controllable ? View.VISIBLE : View.GONE);
        focusControl.setText(Lang.t(inControl ? "Stop control" : "Control"));
        focusTitle.setText(p.name + (inControl ? (p.isPhone() ? "\nTap, swipe and type" : "\nTap the screen to click") : ""));
        if (phoneKeys != null) phoneKeys.setVisibility(inControl && p.isPhone() ? View.VISIBLE : View.GONE);
    }

    private void onControlPressed() {
        MeetingSession s = MeetingSession.current;
        if (s == null || focusId < 0) return;
        if (s.controlling.contains(focusId)) {
            s.stopControl(focusId);
        } else {
            Room.Person p = s.person(focusId);
            if (p != null && !p.sharing) {
                Toast.makeText(this, p.name + " will be asked to share and allow control.", Toast.LENGTH_SHORT).show();
            }
            s.requestControl(focusId);
            Toast.makeText(this, "Asked for control. Waiting for them to click Allow…", Toast.LENGTH_LONG).show();
        }
        updateFocusBar(s);
    }

    private LinearLayout phoneKeys;
    private long lastMoveSent;

    /** Back, Home, Recent apps and Type, for helping on a phone. */
    private LinearLayout phoneKeysBar(int targetId) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        int p = Ui.dp(this, 6);
        bar.setPadding(p, p, p, 0);
        String[] labels = {Lang.t("Back"), Lang.t("Home"), Lang.t("Apps"), Lang.t("Type…")};
        for (int i = 0; i < labels.length; i++) {
            Button b = Ui.button(this, labels[i], i == 3);
            b.setTextSize(13);
            final int which = i;
            b.setOnClickListener(v -> {
                MeetingSession s = MeetingSession.current;
                if (s == null) return;
                if (which == 0) s.phoneButton(targetId, Room.GLOBAL_BACK);
                else if (which == 1) s.phoneButton(targetId, Room.GLOBAL_HOME);
                else if (which == 2) s.phoneButton(targetId, Room.GLOBAL_RECENTS);
                else askTypeText(targetId);
            });
            bar.addView(b, weighted(i == 0 ? 0 : 4));
        }
        bar.setVisibility(View.GONE);
        return bar;
    }

    private void askTypeText(int targetId) {
        EditText box = Ui.input(this, "Text to type on their phone", InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this)
                .setTitle("Type on their phone")
                .setMessage("First tap the box on their screen where the text should go.")
                .setView(box)
                .setPositiveButton("Type", (d, w) -> {
                    MeetingSession s = MeetingSession.current;
                    if (s != null) s.typeText(targetId, box.getText().toString(), false);
                })
                .setNeutralButton("Type + Enter", (d, w) -> {
                    MeetingSession s = MeetingSession.current;
                    if (s != null) s.typeText(targetId, box.getText().toString(), true);
                })
                .setNegativeButton("Delete 1", (d, w) -> {
                    MeetingSession s = MeetingSession.current;
                    if (s != null) s.deleteChar(targetId);
                })
                .show();
    }

    /** Finger on the big picture: on a phone it becomes taps, swipes and long presses; on a PC, mouse clicks and drags. */
    private void onFocusTouch(MotionEvent e) {
        MeetingSession s = MeetingSession.current;
        if (s == null || focusId < 0 || !s.controlling.contains(focusId)) return;
        float[] n = toScreen(e.getX(), e.getY());
        if (n == null) return;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            s.pointer(focusId, Room.IN_DOWN, n[0], n[1]);
        } else if (a == MotionEvent.ACTION_MOVE) {
            long now = System.currentTimeMillis();
            if (now - lastMoveSent < 40) return;
            lastMoveSent = now;
            s.pointer(focusId, Room.IN_MOVE, n[0], n[1]);
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            s.pointer(focusId, Room.IN_UP, n[0], n[1]);
        }
    }

    /** Converts a point on the big picture to 0..1 across the other screen (clamped to its edges). */
    private float[] toScreen(float x, float y) {
        ImageView img = focusImage;
        if (img == null) return null;
        Drawable d = img.getDrawable();
        if (d == null) return null;
        float iw = d.getIntrinsicWidth();
        float ih = d.getIntrinsicHeight();
        float vw = img.getWidth() - img.getPaddingLeft() - img.getPaddingRight();
        float vh = img.getHeight() - img.getPaddingTop() - img.getPaddingBottom();
        if (iw <= 0 || ih <= 0 || vw <= 0 || vh <= 0) return null;
        float k = Math.min(vw / iw, vh / ih);
        float left = img.getPaddingLeft() + (vw - iw * k) / 2f;
        float top = img.getPaddingTop() + (vh - ih * k) / 2f;
        return new float[]{Room.clamp01((x - left) / (iw * k)), Room.clamp01((y - top) / (ih * k))};
    }

    @SuppressWarnings("unused")
    private void onFocusTap(float x, float y) {
        MeetingSession s = MeetingSession.current;
        ImageView img = focusImage;
        if (s == null || img == null || focusId < 0 || !s.controlling.contains(focusId)) return;
        Drawable d = img.getDrawable();
        if (d == null) return;
        float iw = d.getIntrinsicWidth();
        float ih = d.getIntrinsicHeight();
        float vw = img.getWidth() - img.getPaddingLeft() - img.getPaddingRight();
        float vh = img.getHeight() - img.getPaddingTop() - img.getPaddingBottom();
        if (iw <= 0 || ih <= 0 || vw <= 0 || vh <= 0) return;
        float k = Math.min(vw / iw, vh / ih);
        float left = img.getPaddingLeft() + (vw - iw * k) / 2f;
        float top = img.getPaddingTop() + (vh - ih * k) / 2f;
        float nx = (x - left) / (iw * k);
        float ny = (y - top) / (ih * k);
        if (nx < 0 || nx > 1 || ny < 0 || ny > 1) return;
        s.tap(focusId, nx, ny);
    }

    private void updateCount(MeetingSession s) {
        if (countView == null) return;
        int n = s.people.size();
        if (s.webinar()) {
            countView.setText(n + (n == 1 ? " speaker · " : " speakers · ") + s.attendeeCount + " watching");
            return;
        }
        countView.setText(n == 0 ? "Connecting…" : n == 1 ? "1 person in the room" : n + " people in the room");
    }

    private static String moreLabel(MeetingSession s) {
        int n = s.unreadChat + (s.amMod() ? s.waitList.size() : 0);
        return n > 0 ? "More (" + n + ")" : "More";
    }

    private static String peopleKey(MeetingSession s) {
        StringBuilder sb = new StringBuilder();
        sb.append(s.waiting).append(s.roomFlags).append(s.waitList.size()).append(s.speaking).append(s.myRoom).append('|');
        for (Room.Person p : s.people) {
            sb.append(p.id).append(p.sharing).append(p.micOn).append(p.cameraOn).append(p.host).append(p.cohost).append(p.hand).append(p.room)
                    .append(s.controlling.contains(p.id)).append(',');
        }
        return sb.append(s.internetStatus).toString();
    }

    // ------------------------------------------------------------------ mic + share

    /** Webinar attendees watch; they ask to speak by raising a hand. */
    private boolean blockedAsAttendee(MeetingSession s) {
        if (!s.attendee()) return false;
        Toast.makeText(this, "In this webinar only the speakers talk and share. Raise your hand (More) to ask "
                + "to speak, or send a question in Chat.", Toast.LENGTH_LONG).show();
        return true;
    }

    private void toggleMic() {
        MeetingSession s = MeetingSession.current;
        if (s == null) return;
        if (!s.micOn && blockedAsAttendee(s)) return;
        if (s.micOn) {
            s.setMic(false);
            MeetingService.update(this);
            refreshButtons(s);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
            return;
        }
        if (!s.setMic(true)) {
            Toast.makeText(this, "Could not turn on the microphone.", Toast.LENGTH_SHORT).show();
            return;
        }
        MeetingService.update(this);
        refreshButtons(s);
    }

    private void toggleCamera() {
        MeetingSession s = MeetingSession.current;
        if (s == null) return;
        if (!s.cameraOn && blockedAsAttendee(s)) return;
        if (s.cameraOn) {
            startService(new Intent(this, MeetingService.class).setAction(MeetingService.ACTION_CAMERA_OFF));
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
            return;
        }
        startService(new Intent(this, MeetingService.class).setAction(MeetingService.ACTION_CAMERA_ON));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQUEST_MIC && granted) toggleMic();
        if (requestCode == REQUEST_CAMERA && granted) toggleCamera();
    }

    private void toggleShare() {
        MeetingSession s = MeetingSession.current;
        if (s == null) return;
        if (!s.sharing && blockedAsAttendee(s)) return;
        if (!s.sharing && !s.canShare()) {
            Toast.makeText(this, "The host allows only hosts and co-hosts to share right now.", Toast.LENGTH_LONG).show();
            return;
        }
        if (s.sharing) {
            startService(new Intent(this, MeetingService.class).setAction(MeetingService.ACTION_STOP_SHARE));
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 53);
        }
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQUEST_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_CAPTURE) return;
        if (resultCode != RESULT_OK || data == null) {
            Toast.makeText(this, "Screen sharing was not started.", Toast.LENGTH_SHORT).show();
            return;
        }
        startForegroundService(new Intent(this, MeetingService.class)
                .setAction(MeetingService.ACTION_START_SHARE)
                .putExtra(MeetingService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(MeetingService.EXTRA_PERMISSION, data));
    }

    private void refreshButtons(MeetingSession s) {
        if (micButton != null) micButton.setText(Lang.t(s.micOn ? "Mic on" : "Mic off"));
        if (shareButton != null) shareButton.setText(Lang.t(s.sharing ? "Stop share" : "Share"));
        if (cameraButton != null) cameraButton.setText(Lang.t(s.cameraOn ? "Cam on" : "Camera"));
    }

    private void confirmLeave() {
        MeetingSession s = MeetingSession.current;
        if (s == null) return;
        new AlertDialog.Builder(this)
                .setTitle(s.isHost ? "End the meeting?" : "Leave the meeting?")
                .setMessage(s.isHost ? "Everyone will be disconnected." : "You can join again with the same code.")
                .setPositiveButton(s.isHost ? "End" : "Leave", (d, w) -> {
                    s.ui = null;
                    s.leave();
                    focusId = -1;
                    showSetup();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ------------------------------------------------------------------ MeetingSession.Ui (background threads)

    @Override
    public void refresh() {
        runOnUiThread(() -> {
            MeetingSession s = MeetingSession.current;
            if (s == null) return;
            if (panel != null) {
                if (MeetingExtras.PEOPLE.equals(panel)) {
                    String key = peopleKey(s);
                    if (!key.equals(shownPeopleKey)) {
                        shownPeopleKey = key;
                        openPanel(panel);
                    }
                } else if (MeetingExtras.BOARD.equals(panel) && boardView != null) {
                    boardView.invalidate();
                }
                return;
            }
            String key = peopleKey(s);
            if (!key.equals(shownPeopleKey)) {
                if (focusId >= 0) showFocus(focusId);
                else showMeeting();
            }
            maybeAutoFocus(s);
            refreshButtons(s);
            updateCount(s);
            updateFocusBar(s);
        });
    }

    @Override
    public void onScreen(int personId) {
        runOnUiThread(() -> {
            MeetingSession s = MeetingSession.current;
            if (s == null) return;
            Bitmap screen = s.screens.get(personId);
            Bitmap cam = s.cameras.get(personId);
            Bitmap main = screen != null ? screen : cam;
            if (main == null) return;
            boolean both = screen != null && cam != null;
            if (focusId == personId && focusImage != null) {
                focusImage.setImageBitmap(main);
                if (focusOverlay != null) focusOverlay.setVisibility(View.GONE);
                if (focusCamera != null) {
                    focusCamera.setVisibility(both ? View.VISIBLE : View.GONE);
                    if (both) focusCamera.setImageBitmap(cam);
                }
            } else {
                ImageView iv = tileImages.get(personId);
                if (iv != null) iv.setImageBitmap(main);
                View overlay = tileOverlays.get(personId);
                if (overlay != null) overlay.setVisibility(View.GONE);
                ImageView pip = tileCameras.get(personId);
                if (pip != null) {
                    pip.setVisibility(both ? View.VISIBLE : View.GONE);
                    if (both) pip.setImageBitmap(cam);
                }
            }
        });
    }

    @Override
    public void captionsChanged() {
        runOnUiThread(this::renderCaptions);
    }

    /** Shows the latest captions (last 6 seconds) of the people in my room. */
    private void renderCaptions() {
        MeetingSession s = MeetingSession.current;
        TextView cv = captionView;
        if (s == null || cv == null) return;
        cv.removeCallbacks(captionFade);
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        if (s.showCaptions) {
            for (java.util.Map.Entry<Integer, String[]> e : s.captions.entrySet()) {
                if (now - Long.parseLong(e.getValue()[1]) > 6000) {
                    s.captions.remove(e.getKey());
                    continue;
                }
                String t = e.getValue()[0];
                if (t.length() > 120) t = "…" + t.substring(t.length() - 120);
                if (sb.length() > 0) sb.append('\n');
                sb.append(e.getKey() == s.myId ? "You" : s.nameOf(e.getKey())).append(": ").append(t);
            }
        }
        cv.setText(sb.toString());
        cv.setVisibility(sb.length() == 0 ? View.GONE : View.VISIBLE);
        if (sb.length() > 0) cv.postDelayed(captionFade, 1000);
    }

    @Override
    public void extrasChanged(String toastText) {
        runOnUiThread(() -> {
            MeetingSession s = MeetingSession.current;
            if (s == null) return;
            boolean chatOpen = MeetingExtras.CHAT.equals(panel);
            if (toastText != null && !(chatOpen && !toastText.startsWith("New poll"))) {
                Toast.makeText(this, toastText, Toast.LENGTH_SHORT).show();
            }
            if (chatOpen) {
                keepChatDraft();
                MeetingExtras.showChat(this, s);
            } else if (MeetingExtras.BOARD.equals(panel) && boardView != null) {
                boardView.invalidate();
            } else if (MeetingExtras.PEOPLE.equals(panel)) {
                MeetingExtras.showPeople(this, s);
            }
            if (moreButton != null) moreButton.setText(moreLabel(s));
            Room.Poll p = s.poll;
            if (p != null && p.open && p.id != lastPollShown && !s.votedPolls.contains(p.id)) {
                lastPollShown = p.id;
                MeetingExtras.showPoll(this, s, p);
            }
        });
    }

    @Override
    public void toast(String text) {
        runOnUiThread(() -> Toast.makeText(this, text, Toast.LENGTH_LONG).show());
    }

    @Override
    public void closed(String reason) {
        runOnUiThread(() -> {
            focusId = -1;
            Toast.makeText(this, reason, Toast.LENGTH_LONG).show();
            showSetup();
        });
    }
}
