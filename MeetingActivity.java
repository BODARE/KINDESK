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
    private LinearLayout barHolder;
    private LinearLayout admitHolder;
    private TextView timerView;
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
    /** Kindesk Fleet: control many phones from this one. */
    static final String EXTRA_FLEET = "fleet";
    private boolean pendingFleet;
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
        if (askedForOtherModule()) {
            askLeaveForModule();
        } else {
            showMeeting();
        }
    }

    /** A home-screen module was tapped (it set one of the pending flags). */
    private boolean askedForOtherModule() {
        return pendingGetHelp || pendingShareScreen || pendingViewPhone || pendingViewCode != null || pendingNew
                || pendingFleet || pendingStart != null;
    }

    private AlertDialog switchDialog;

    /** A session is still running and another module was opened: leave it, or go back to it. Never just show the old one. */
    private void askLeaveForModule() {
        if (switchDialog != null && switchDialog.isShowing()) return;
        MeetingSession s = MeetingSession.current;
        if (s == null) {
            showSetup();
            return;
        }
        s.ui = this;
        if (s.people.size() <= 1 && s.controlledBy < 0 && s.controlling.isEmpty()) {
            // Nobody else is in it (for example still waiting for a helper): end it quietly and open the new module.
            s.ui = null;
            s.leave();
            focusId = -1;
            panel = null;
            showSetup();
            return;
        }
        showMeeting();
        switchDialog = new AlertDialog.Builder(this)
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
                        pendingFleet = false;
                        pendingHelpCode = null;
                        pendingStart = null;
                        showMeeting();
                    })
                    .setCancelable(false)
                    .show();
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
        if (intent.getBooleanExtra(EXTRA_FLEET, false)) {
            pendingFleet = true;
            intent.removeExtra(EXTRA_FLEET);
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
        if (s != null && askedForOtherModule()) {
            askLeaveForModule(); // opened from another module while an old session runs in the background
        } else if (s != null) {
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
        MeetingSession s = MeetingSession.current;
        if (s == null) {
            super.onBackPressed();
            return;
        }
        if (s.people.size() <= 1 && s.controlledBy < 0 && s.controlling.isEmpty()) {
            // Alone in it (waiting, or everyone left): Back simply ends it, so the next module opens cleanly.
            s.ui = null;
            s.leave();
            super.onBackPressed();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Leave this session?"))
                .setMessage(Lang.t("You can leave now, or keep it running and come back from the home screen."))
                .setPositiveButton(Lang.t("Leave"), (d, w) -> {
                    s.ui = null;
                    s.leave();
                    finish();
                })
                .setNeutralButton(Lang.t("Keep running"), (d, w) -> finish())
                .setNegativeButton(Lang.t("Cancel"), null)
                .show();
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
                MeetingSession s = MeetingSession.host(this, name.getText().toString(), savedServer(), null, true);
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
        sb.setColor(0xFFF4F0FF);
        sb.setCornerRadius(Ui.dp(this, 18));
        safe.setBackground(sb);
        safe.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        safe.addView(Ui.text(this, Lang.t("Private by design"), 15, 0xFF5B21B6, true));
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
        if (pendingFleet) {
            pendingFleet = false;
            try {
                MeetingSession s = MeetingSession.hostFleet(this, nameOrPhone(), savedServer());
                s.ui = this;
                showMeeting();
                new AlertDialog.Builder(this)
                        .setTitle(Lang.t("Kindesk Fleet is ready"))
                        .setMessage(Lang.t("Control many phones from this one:\n\n1. Send the code or link to every phone.\n"
                                + "2. On each phone: open Kindesk, tap Join with code.\n3. Here: More → Control all phones.\n"
                                + "4. Each phone taps Share and allow (once).\n5. More → Same tap on all phones. Now every tap, "
                                + "swipe and text you do on one phone happens on all of them.\n\nWorks best when all phones "
                                + "are the same model and on the same screen."))
                        .setPositiveButton(Lang.t("Send code"), (d, w) -> shareInvite(s))
                        .show();
            } catch (IOException e) {
                Toast.makeText(this, "Could not start Kindesk Fleet on this phone.", Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (pendingNew) {
            pendingNew = false;
            try {
                MeetingSession s = MeetingSession.host(this, nameOrPhone(), savedServer(), null, true);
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

    /** A help request waiting for the one-time remote-help switch: {name, circle code, helper}. */
    private String[] afterSetup;

    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        RelayLink.warmUp(savedServer());
        String[] a = afterSetup;
        if (a != null && MeetingSession.current == null && RemoteControlService.isOn(this)) {
            afterSetup = null;
            startGetHelp(a[0], a[1], a[2]);
        }
        resumeWaitingHelper(0);
    }

    /** Back from Settings with remote help switched on: show the Allow window by itself (the service may take a moment). */
    private void resumeWaitingHelper(int tries) {
        MeetingSession s = MeetingSession.current;
        if (s == null || s.pendingControlFrom < 0 || allowOpen) return;
        if (RemoteControlService.isOn(this) && RemoteControlService.instance != null) {
            if (setupDialog != null && setupDialog.isShowing()) setupDialog.dismiss();
            s.resumePending();
        } else if (RemoteControlService.isOn(this) && tries < 10) {
            root.postDelayed(() -> resumeWaitingHelper(tries + 1), 300);
        }
    }

    private boolean allowOpen;
    private AlertDialog setupDialog;

    /** Installed from an APK file (not the Play Store): Android 13+ blocks the remote help switch until allowed. */
    private boolean restrictedSettingsLikely() {
        if (Build.VERSION.SDK_INT < 33) return false;
        try {
            String from = Build.VERSION.SDK_INT >= 30
                    ? getPackageManager().getInstallSourceInfo(getPackageName()).getInstallingPackageName()
                    : getPackageManager().getInstallerPackageName(getPackageName());
            return !"com.android.vending".equals(from);
        } catch (Exception e) {
            return true;
        }
    }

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
            // Carry on by itself when the person comes back from Settings with the switch on.
            afterSetup = new String[] {name, circleCode, helper};
            needControlSetup(null);
            return;
        }
        afterSetup = null;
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
        runOnUiThread(() -> {
            if (setupDialog != null && setupDialog.isShowing()) return;
            boolean restricted = restrictedSettingsLikely();
            boolean stopped = RemoteControlService.isOn(this) && RemoteControlService.instance == null;
            boolean strictBrand = PhoneCheck.strictBrand();
            String steps = stopped
                    ? Lang.t("Remote help is switched on, but this phone stopped it in the background (common on Oppo, "
                    + "Vivo, Realme and Xiaomi).\n\nFIX \u2013 Tap Open settings \u2192 Installed apps \u2192 Kindesk "
                    + "remote help \u2192 switch it OFF, then ON again \u2192 Allow. Then come back to Kindesk.\n\n"
                    + "So it doesn't stop again: tap Battery settings below \u2192 Battery \u2192 Allow background "
                    + "activity / No restrictions, and turn on Auto-start (or Auto-launch) for Kindesk.")
                    : restricted
                    ? Lang.t("Android needs one switch so a helper can tap and type for you. Because Kindesk was installed "
                    + "from a file (not the Play Store), Android first asks you to allow it:\n\n"
                    + "STEP 1 \u2013 Tap Allow restricted setting below. On the Kindesk page tap \u22EE (top right) \u2192 "
                    + "Allow restricted settings \u2192 confirm.\n\n"
                    + "STEP 2 \u2013 Tap Open settings below \u2192 Installed apps \u2192 Kindesk remote help \u2192 "
                    + "switch it on \u2192 Allow.\n\nSTEP 3 \u2013 Come back to Kindesk. The Allow window opens by itself.\n\n"
                    + "After a Kindesk update Android may switch it off again: then do Step 2 again.")
                    : Lang.t("Android needs one switch so a helper can tap and type for you:\n\n"
                    + "1. Tap Open settings.\n2. Tap Installed apps (or Downloaded apps).\n"
                    + "3. Tap Kindesk remote help, switch it on and tap Allow.\n"
                    + "4. Come back to Kindesk. The Allow window opens by itself.");
            AlertDialog.Builder b = new AlertDialog.Builder(this)
                    .setTitle(Lang.t("Switch on remote help"))
                    .setMessage((name != null ? Lang.t("{name} wants to help by controlling this phone.", name) + "\n\n" : "")
                            + steps + "\n\n" + Lang.t("You still tap Allow each time, and banking, UPI and password screens "
                            + "stay hidden."))
                    .setPositiveButton(Lang.t("Open settings"), (d, w) -> PhoneCheck.openAccessibility(this))
                    .setNegativeButton(Lang.t("Not now"), (d, w) -> {
                        MeetingSession s = MeetingSession.current;
                        if (s != null && s.pendingControlFrom >= 0) s.refuseControl(s.pendingControlFrom);
                    })
                    .setCancelable(false);
            if (stopped || (strictBrand && !restricted)) {
                b.setNeutralButton(Lang.t("Battery settings"), (d, w) -> {
                    // Brand page first (Auto-start on Oppo / Vivo / Xiaomi ...), else the app's Battery page.
                    if (PhoneCheck.strictBrand() && !PhoneCheck.autoStartChecked(this)) {
                        PhoneCheck.markAutoStartChecked(this);
                        PhoneCheck.openAutoStart(this);
                    } else {
                        PhoneCheck.openBattery(this);
                    }
                    Toast.makeText(this, Lang.t(PhoneCheck.batterySteps()) + "  " + Lang.t(PhoneCheck.autoStartSteps()),
                            Toast.LENGTH_LONG).show();
                    root.postDelayed(() -> {
                        MeetingSession s = MeetingSession.current;
                        if (s != null && RemoteControlService.instance == null) needControlSetup(name);
                    }, 1500);
                });
            } else if (restricted) {
                b.setNeutralButton(Lang.t("Allow restricted setting"), (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (RuntimeException ignored) {
                        // No app page.
                    }
                    // Show the steps again when they come back, for Step 2.
                    root.postDelayed(() -> {
                        MeetingSession s = MeetingSession.current;
                        if (s != null && s.pendingControlFrom >= 0 && !RemoteControlService.isOn(this)) {
                            needControlSetup(name);
                        }
                    }, 1500);
                });
            }
            setupDialog = b.show();
        });
    }

    /** Three clear choices, as big cards: let them control, tap only, or only show my screen. */
    private View accessPicker(byte[] chosen) {
        return accessCards(chosen, MeetingSession.current == null || MeetingSession.current.trustedForControl(), null, null);
    }

    static String allowLabel(byte level) {
        return level == Room.ACCESS_VIEW ? "Show my screen" : level == Room.ACCESS_TAP ? "Allow tapping" : "Allow control";
    }

    private View accessCards(byte[] chosen, boolean trusted, String name, java.util.function.Consumer<Byte> changed) {
        if (!trusted) chosen[0] = Room.ACCESS_VIEW;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        String[][] opts = {
                {"\u270B", Lang.t("Let them control my phone"), Lang.t("They can tap, swipe and type for you, like sitting "
                        + "with your phone. Best when you want them to fix something.")},
                {"\uD83D\uDC46", Lang.t("Tap only, no typing"), Lang.t("They can open apps and press buttons. Typing stays "
                        + "with you.")},
                {"\uD83D\uDC40", Lang.t("Only show my screen"), Lang.t("They just watch and tell you what to do. You do "
                        + "all the tapping.")}};
        byte[] levels = {Room.ACCESS_FULL, Room.ACCESS_TAP, Room.ACCESS_VIEW};
        LinearLayout[] cards = new LinearLayout[3];
        TextView[] ticks = new TextView[3];
        Runnable paint = () -> {
            for (int i = 0; i < 3; i++) {
                boolean on = levels[i] == chosen[0];
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(Ui.dp(this, 16));
                g.setColor(on ? 0xFFF3EEFF : 0xFFFFFFFF);
                g.setStroke(Ui.dp(this, on ? 2 : 1), on ? Ui.VIOLET : 0xFFE6E3F2);
                cards[i].setBackground(g);
                ticks[i].setText(on ? "\u2714" : "");
            }
        };
        for (int i = 0; i < 3; i++) {
            final byte level = levels[i];
            boolean locked = !trusted && level != Room.ACCESS_VIEW;
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.HORIZONTAL);
            c.setGravity(Gravity.CENTER_VERTICAL);
            int pad = Ui.dp(this, 14);
            c.setPadding(pad, pad, pad, pad);
            TextView icon = Ui.text(this, locked ? "\uD83D\uDD12" : opts[i][0], 26, Ui.INK, false);
            c.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 44), LinearLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            String title = opts[i][1] + (i == 0 && trusted ? "  \u00B7 " + Lang.t("Recommended") : "");
            words.addView(Ui.text(this, title, 15, Ui.INK, true));
            words.addView(Ui.text(this, locked ? Lang.t("Locked: {name} is not in your family circle.", name == null
                    ? Lang.t("this person") : name) : opts[i][2], 12.5f, 0xFF5B5675, false));
            c.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView tick = Ui.text(this, "", 20, Ui.VIOLET, true);
            c.addView(tick);
            ticks[i] = tick;
            cards[i] = c;
            if (locked) {
                c.setAlpha(0.5f);
            } else {
                c.setOnClickListener(v -> {
                    chosen[0] = level;
                    paint.run();
                    if (changed != null) changed.accept(level);
                });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, i == 0 ? 0 : 10);
            box.addView(c, lp);
        }
        paint.run();
        return box;
    }

    // "Allow control this time" for someone outside the circle: needs the phone's own lock, never during a call.
    private static final int REQUEST_TRUST_ONCE = 53;
    private int trustFrom = -1;
    private String trustName;
    private boolean trustShareFirst;

    private void askTrustOnce(int fromId, String name, boolean shareFirst) {
        if (MeetingSession.onPhoneCall(this)) {
            Toast.makeText(this, Lang.t("Hang up first"), Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Is {name} really family or someone you know?", name))
                .setMessage(Lang.t("Only say yes if you know this person well and you asked them for help.\n\n\u26A0 If "
                        + "someone called you and said they are from a bank, police, a courier, a phone company or the "
                        + "government, say No. That is a scam.\n\nThis lasts only for this session."))
                .setNegativeButton(Lang.t("No"), (d, w) -> {
                    MeetingSession s = MeetingSession.current;
                    if (s != null) s.refuseControl(fromId);
                })
                .setPositiveButton(Lang.t("Yes, I know them"), (d, w) -> {
                    trustFrom = fromId;
                    trustName = name;
                    trustShareFirst = shareFirst;
                    android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                    Intent i = km == null || !km.isDeviceSecure() ? null : km.createConfirmDeviceCredentialIntent(
                            Lang.t("Allow control this time"), Lang.t("Use your fingerprint, PIN or pattern"));
                    if (i == null) onActivityResult(REQUEST_TRUST_ONCE, RESULT_OK, null);
                    else startActivityForResult(i, REQUEST_TRUST_ONCE);
                })
                .show();
    }

    /** The one window that asks "can {name} control this phone?", with the choice as three big cards. */
    private void allowWindow(int fromId, String name, boolean shareFirst) {
        MeetingSession s = MeetingSession.current;
        if (s == null) return;
        boolean trusted = s.trustedForControl();
        byte[] chosen = {trusted ? Room.ACCESS_FULL : Room.ACCESS_VIEW};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, p, p, Ui.dp(this, 6));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView av = Ui.text(this, name == null || name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(), 22,
                0xFFFFFFFF, true);
        av.setGravity(Gravity.CENTER);
        GradientDrawable ag = new GradientDrawable();
        ag.setShape(GradientDrawable.OVAL);
        ag.setColor(Ui.VIOLET);
        av.setBackground(ag);
        head.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));
        LinearLayout hw = new LinearLayout(this);
        hw.setOrientation(LinearLayout.VERTICAL);
        hw.setPadding(Ui.dp(this, 14), 0, 0, 0);
        hw.addView(Ui.text(this, name, 20, Ui.INK, true));
        hw.addView(Ui.text(this, Lang.t("wants to help you on this phone"), 14, 0xFF5B5675, false));
        head.addView(hw);
        box.addView(head);
        TextView ask = Ui.text(this, Lang.t("Choose what {name} can do:", name), 15, Ui.INK, true);
        box.addView(ask, Ui.wide(this, 18));
        Button[] allowBtn = new Button[1];
        View cards = accessCards(chosen, trusted, name, level -> {
            if (allowBtn[0] != null) allowBtn[0].setTag(Lang.t(allowLabel(level)));
        });
        box.addView(cards, Ui.wide(this, 10));
        AlertDialog[] dlg = new AlertDialog[1];
        if (!trusted) {
            TextView why = Ui.text(this, Lang.t("\uD83D\uDD12 For safety, people outside your family circle can only see "
                    + "your screen."), 13, 0xFF8A4B00, true);
            GradientDrawable wg = new GradientDrawable();
            wg.setColor(0xFFFFF4E0);
            wg.setCornerRadius(Ui.dp(this, 12));
            why.setBackground(wg);
            why.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
            box.addView(why, Ui.wide(this, 12));
            Button once = Ui.button(this, Lang.t("{name} is family: allow control this time", name), false);
            once.setAllCaps(false);
            once.setOnClickListener(v -> {
                if (dlg[0] != null) dlg[0].dismiss();
                askTrustOnce(fromId, name, shareFirst);
            });
            box.addView(once, Ui.wide(this, 8));
        }
        if (MeetingSession.onPhoneCall(this)) box.addView(callWarning(), Ui.wide(this, 12));
        String note = (shareFirst ? Lang.t("Next, Android asks to start sharing: tap Start now.") + "\n" : "")
                + Lang.t("\u26A0 Allow only people you know. Banks, police, couriers and companies never ask for this. "
                + "Banking, UPI and password screens stay hidden, and a red Stop bar stays on top.");
        box.addView(Ui.text(this, note, 12, 0xFF6B6790, false), Ui.wide(this, 14));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        String label = Lang.t(shareFirst ? "Share and allow" : allowLabel(chosen[0]));
        allowOpen = true;
        dlg[0] = new AlertDialog.Builder(this)
                .setOnDismissListener(x -> allowOpen = false)
                .setView(sv)
                .setNegativeButton(Lang.t("Don't allow"), (x, w) -> {
                    if (shareFirst) s.allowAfterShare = -1;
                    s.refuseControl(fromId);
                    backToTheirApp();
                })
                .setPositiveButton(label, (x, w) -> {
                    if (shareFirst) {
                        s.myAccess = chosen[0];
                        s.allowAfterShare = fromId;
                        s.controlStatus(fromId, Room.CS_SHARING);
                        toggleShare();
                    } else {
                        s.allowControl(fromId, chosen[0]);
                        backToTheirApp();
                    }
                })
                .setCancelable(false)
                .show();
        Button b = dlg[0].getButton(AlertDialog.BUTTON_POSITIVE);
        if (!shareFirst) allowBtn[0] = b;
        guardAllow(b, label, 3);
    }

    /** The call guard's message: shown while a phone call is going on. */
    private View callWarning() {
        TextView w = Ui.text(this, Lang.t("\u26A0 You are on a phone call. Scammers call and ask people to allow control. "
                + "Hang up first. If this is really your family, talk inside Kindesk instead."), 13, 0xFFFFFFFF, true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFD92D20);
        g.setCornerRadius(Ui.dp(this, 12));
        w.setBackground(g);
        w.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        return w;
    }

    /** Keeps the Allow button off during the countdown and during any phone call, checking every second. */
    private void guardAllow(Button allow, String label, int countdown) {
        if (allow == null) return;
        long readyAt = System.currentTimeMillis() + countdown * 1000L;
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (!allow.isAttachedToWindow()) return;
                long left = (readyAt - System.currentTimeMillis() + 999) / 1000;
                boolean call = MeetingSession.onPhoneCall(MeetingActivity.this);
                allow.setEnabled(!call && left <= 0);
                String now = allow.getTag() instanceof String ? (String) allow.getTag() : label;
                allow.setText(call ? Lang.t("Hang up first") : left > 0 ? now + " (" + left + ")" : now);
                allow.postDelayed(this, 1000);
            }
        };
        tick.run();
    }

    /** While being helped: change how much the helper can do. */
    private void askChangeAccess(MeetingSession s) {
        byte[] chosen = {s.myAccess};
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Change access"))
                .setView(accessPicker(chosen))
                .setNegativeButton(Lang.t("Cancel"), null)
                .setPositiveButton(Lang.t("Save"), (d, w) -> s.changeAccess(chosen[0]))
                .show();
    }

    @Override
    public void askShareAndAllow(int fromId, String name) {
        runOnUiThread(() -> allowWindow(fromId, name, true));
    }

    @Override
    public void askAllowControl(int fromId, String name) {
        runOnUiThread(() -> allowWindow(fromId, name, false));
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
            MeetingSession s = MeetingSession.host(this, name, savedServer(), code, true);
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
        if (focusId < 0) leaveRemoteMode();
        Ui.fitSystemBars(this, Ui.INK);
        if (panel != null) {
            openPanel(panel);
            return;
        }
        if (s.waiting && s.myId < 0) {
            showWaiting(s);
            return;
        }
        if (isShareRoom(s) && focusId < 0) {
            showShareRoom(s);
            return;
        }
        if (isFleetControl(s) && focusId < 0) {
            showFleetRoom(s);
            return;
        }
        if (s.fleetGap > 0 && !s.amMod() && focusId < 0) {
            showFleetMember(s);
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

        // Top bar: title, timer, people count, invite link and participants
        root.addView(topBar(s));
        admitHolder = new LinearLayout(this);
        admitHolder.setOrientation(LinearLayout.VERTICAL);
        root.addView(admitHolder);
        renderAdmit(s);
        startTimer(s);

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

    /** "Share screen" and "I need help" have their own room: one screen goes out, others watch. */
    // ------------------------------------------------------------------ Kindesk Fleet workspaces

    private static final int FLEET_BLUE = 0xFF1F55B5;

    private static boolean isFleetControl(MeetingSession s) {
        return "Kindesk Fleet".equals(s.mode) && s.amMod();
    }

    /** A dark-blue header shared by both fleet screens. */
    private LinearLayout fleetHeader(String title, String sub) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(FLEET_BLUE);
        float hr = Ui.dp(this, 32);
        hb.setCornerRadii(new float[]{0, 0, 0, 0, hr, hr, hr, hr});
        head.setBackground(hb);
        head.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 52));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView pill = Ui.text(this, "KINDESK FLEET", 12, 0xFFFFFFFF, true);
        GradientDrawable pb = new GradientDrawable();
        pb.setColor(0x33FFFFFF);
        pb.setCornerRadius(Ui.dp(this, 12));
        pill.setBackground(pb);
        pill.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        top.addView(pill);
        timerView = Ui.text(this, "00:00", 14, 0xFFD6E2FA, true);
        timerView.setPadding(Ui.dp(this, 10), 0, 0, 0);
        top.addView(timerView);
        head.addView(top);
        head.addView(Ui.text(this, title, 26, 0xFFFFFFFF, true), Ui.wide(this, 14));
        head.addView(Ui.text(this, sub, 14, 0xFFD6E2FA, false), Ui.wide(this, 4));
        return head;
    }

    private void fleetReset() {
        root.removeAllViews();
        root.setBackgroundColor(Ui.PAPER);
        Ui.fitSystemBars(this, FLEET_BLUE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        barHolder = null;
        admitHolder = null;
        countView = null;
        captionView = null;
        tileImages.clear();
        tileOverlays.clear();
        tileCameras.clear();
    }

    private TextView chip(String text, int bg, int fg) {
        TextView c = Ui.text(this, text, 11, fg, true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(Ui.dp(this, 10));
        c.setBackground(g);
        c.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        return c;
    }

    /** The controller's Fleet room: code, counts, the two big switches and a grid of every phone. */
    private void showFleetRoom(MeetingSession s) {
        fleetReset();
        List<Room.Person> phones = new java.util.ArrayList<>();
        for (Room.Person p : s.people) if (p.id != s.myId) phones.add(p);
        int allowed = 0;
        int asked = 0;
        for (Room.Person p : phones) {
            if (s.controlling.contains(p.id)) allowed++;
            else if (s.askedControl.contains(p.id)) asked++;
        }
        int notYet = phones.size() - allowed - asked;

        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(fleetHeader(Lang.t("Control many phones"),
                Lang.t("Every phone taps Allow once. Then one tap here can happen on all of them.")));
        startTimer(s);

        // Code + three counts
        LinearLayout card = Ui.box(this);
        card.setElevation(Ui.dp(this, 6));
        LinearLayout codeRow = new LinearLayout(this);
        codeRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout codeCol = new LinearLayout(this);
        codeCol.setOrientation(LinearLayout.VERTICAL);
        codeCol.addView(Ui.text(this, Lang.t("Fleet code"), 12, Ui.MUTED, true));
        TextView code = Ui.text(this, s.code, 24, Ui.INK, true);
        code.setLetterSpacing(0.06f);
        code.setTextIsSelectable(true);
        codeCol.addView(code);
        codeRow.addView(codeCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button send = Ui.button(this, Lang.t("Send code"), true);
        send.setOnClickListener(v -> shareInvite(s));
        codeRow.addView(send);
        card.addView(codeRow);
        LinearLayout counts = new LinearLayout(this);
        counts.setPadding(0, Ui.dp(this, 14), 0, 0);
        int[][] cs = {{phones.size(), Ui.INK}, {allowed, 0xFF7E3BED}, {asked, 0xFFB85F06}, {notYet, 0xFF8A86A3}};
        String[] cl = {Lang.t("Joined"), Lang.t("Allowed"), Lang.t("Asked"), Lang.t("Not yet")};
        for (int i = 0; i < 4; i++) {
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setGravity(Gravity.CENTER_HORIZONTAL);
            c.addView(Ui.centered(this, String.valueOf(cs[i][0]), 22, cs[i][1], true));
            c.addView(Ui.centered(this, cl[i], 11, Ui.MUTED, false));
            counts.addView(c, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(counts);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(Ui.dp(this, 18), -Ui.dp(this, 36), Ui.dp(this, 18), 0);
        page.addView(card, cardLp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 18));
        page.addView(col);

        // Step 1: ask every phone
        Button ask = Ui.button(this, notYet > 0 ? Lang.t("Ask all phones for control") + " (" + notYet + ")"
                : Lang.t("All phones asked"), notYet > 0);
        ask.setEnabled(notYet > 0);
        ask.setOnClickListener(v -> {
            int n = s.requestControlAll();
            Toast.makeText(this, Lang.t("Asked {name} phones. Each one taps Share and allow.", String.valueOf(n)),
                    Toast.LENGTH_LONG).show();
            showMeeting();
        });
        col.addView(ask, Ui.wide(this, 4));

        // Step 2: same tap on all
        LinearLayout mirror = Ui.box(this);
        mirror.setOrientation(LinearLayout.HORIZONTAL);
        mirror.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout mt = new LinearLayout(this);
        mt.setOrientation(LinearLayout.VERTICAL);
        mt.addView(Ui.text(this, Lang.t("Same tap on all phones"), 16, Ui.INK, true));
        mt.addView(Ui.text(this, allowed >= 2
                ? Lang.t("Open any phone below and tap on it: all {name} allowed phones do the same.", String.valueOf(allowed))
                : Lang.t("Needs at least 2 phones that allowed control."), 12, Ui.MUTED, false), Ui.wide(this, 2));
        mirror.addView(mt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(s.mirrorAll);
        sw.setEnabled(allowed >= 2);
        sw.setOnCheckedChangeListener((b, on) -> {
            s.mirrorAll = on;
            Toast.makeText(this, on ? Lang.t("Same tap on all phones: ON") : Lang.t("Same tap on all phones: OFF"),
                    Toast.LENGTH_SHORT).show();
        });
        mirror.addView(sw);
        col.addView(mirror, Ui.wide(this, 12));

        // How "same tap" works: by the button's name (any phones) or the exact spot (same models)
        LinearLayout modes = new LinearLayout(this);
        String[][] mt2 = {{Lang.t("Smart"), Lang.t("Same button by its name. Any phone models.")},
                {Lang.t("Exact spot"), Lang.t("Same place on the screen. Same model phones only.")}};
        for (int i = 0; i < 2; i++) {
            final boolean smart = i == 0;
            boolean on = s.smartMirror == smart;
            LinearLayout m = new LinearLayout(this);
            m.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable mg = new GradientDrawable();
            mg.setColor(on ? 0xFFE0EAFB : 0xFFFFFFFF);
            mg.setCornerRadius(Ui.dp(this, 14));
            mg.setStroke(Ui.dp(this, on ? 2 : 1), on ? FLEET_BLUE : 0xFFE4E1F2);
            m.setBackground(mg);
            m.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
            m.addView(Ui.text(this, (on ? "\u25C9 " : "\u25CB ") + mt2[i][0], 14, on ? FLEET_BLUE : Ui.INK, true));
            m.addView(Ui.text(this, mt2[i][1], 11, Ui.MUTED, false), Ui.wide(this, 2));
            m.setClickable(true);
            m.setOnClickListener(v -> {
                s.smartMirror = smart;
                showMeeting();
            });
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i == 1) ml.leftMargin = Ui.dp(this, 8);
            modes.addView(m, ml);
        }
        col.addView(modes, Ui.wide(this, 8));

        // Fleet actions: one tap, every allowed phone, found by name (works on different phones)
        if (allowed >= 1) {
            LinearLayout acts = Ui.box(this);
            acts.addView(Ui.text(this, Lang.t("Do on all phones"), 16, Ui.INK, true));
            if (!s.lastFleetAction.isEmpty()) {
                int missed = s.fleetMiss.size();
                acts.addView(Ui.text(this, Lang.t("Last") + ": " + s.lastFleetAction + (missed > 0
                        ? " · " + Lang.t("not found on {name} phones", String.valueOf(missed)) : " · \u2713"), 12,
                        missed > 0 ? 0xFFB42318 : 0xFF5B21B6, true), Ui.wide(this, 2));
            }
            String[] an = {Lang.t("Tap a button"), Lang.t("Open an app"), Lang.t("Open a link"), Lang.t("Type"),
                    Lang.t("Home"), Lang.t("Back")};
            LinearLayout arow = null;
            for (int i = 0; i < an.length; i++) {
                if (i % 3 == 0) {
                    arow = new LinearLayout(this);
                    acts.addView(arow, Ui.wide(this, 8));
                }
                final int which = i;
                Button b = Ui.button(this, an[i], false);
                b.setTextSize(13);
                b.setOnClickListener(v -> fleetAction(s, which));
                LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f);
                if (i % 3 != 0) bl.leftMargin = Ui.dp(this, 6);
                arow.addView(b, bl);
            }
            col.addView(acts, Ui.wide(this, 12));
        }

        // Kindesk Tools: setup recipes
        if (allowed >= 1 && Tools.usable(this, Tools.RECIPES)) {
            LinearLayout rc = Ui.box(this);
            rc.addView(Ui.text(this, Lang.t("Setup recipes"), 16, Ui.INK, true));
            String status = s.recordingRecipe
                    ? Lang.t("Recording: {name} steps. Use Smart taps and the buttons above.", String.valueOf(s.recipeSteps.size()))
                    : !s.recipeProgress.isEmpty() ? s.recipeProgress
                    : Lang.t("Do a setup once, save it, and run it on every phone next time.");
            rc.addView(Ui.text(this, status, 12, s.recordingRecipe ? 0xFFB42318 : Ui.MUTED, s.recordingRecipe),
                    Ui.wide(this, 2));
            LinearLayout rr = new LinearLayout(this);
            Button rec = Ui.button(this, s.recordingRecipe ? Lang.t("Stop and save") : Lang.t("Record"), s.recordingRecipe);
            rec.setOnClickListener(v -> {
                if (!s.recordingRecipe) {
                    s.recipeSteps.clear();
                    s.recordingRecipe = true;
                    showMeeting();
                    return;
                }
                s.recordingRecipe = false;
                if (s.recipeSteps.isEmpty()) {
                    showMeeting();
                    return;
                }
                EditText nm = Ui.input(this, Lang.t("Recipe name, e.g. Weather app setup"), InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
                new AlertDialog.Builder(this)
                        .setTitle(Lang.t("Save recipe ({name} steps)", String.valueOf(s.recipeSteps.size())))
                        .setView(nm)
                        .setNegativeButton(Lang.t("Cancel"), (d, w) -> showMeeting())
                        .setPositiveButton(Lang.t("Save"), (d, w) -> {
                            String n = nm.getText().toString().trim();
                            MeetingSession.saveRecipe(this, n.isEmpty() ? "Recipe" : n, s.recipeSteps);
                            showMeeting();
                        })
                        .show();
            });
            Button run = Ui.button(this, Lang.t("Run a recipe"), false);
            run.setOnClickListener(v -> {
                java.util.LinkedHashMap<String, java.util.List<String[]>> all = MeetingSession.loadRecipes(this);
                if (all.isEmpty()) {
                    Toast.makeText(this, Lang.t("No recipes yet. Tap Record first."), Toast.LENGTH_LONG).show();
                    return;
                }
                String[] names = all.keySet().toArray(new String[0]);
                new AlertDialog.Builder(this).setTitle(Lang.t("Run a recipe")).setItems(names, (d, w) ->
                        new AlertDialog.Builder(this)
                                .setTitle(names[w])
                                .setMessage(Lang.t("{name} steps on every allowed phone.", String.valueOf(all.get(names[w]).size())))
                                .setNeutralButton(Lang.t("Delete"), (d2, w2) -> {
                                    MeetingSession.deleteRecipe(this, names[w]);
                                    showMeeting();
                                })
                                .setNegativeButton(Lang.t("Cancel"), null)
                                .setPositiveButton(Lang.t("Run"), (d2, w2) -> s.runRecipe(names[w], all.get(names[w])))
                                .show()).show();
            });
            LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            l1.rightMargin = Ui.dp(this, 8);
            rr.addView(rec, l1);
            rr.addView(run, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            rc.addView(rr, Ui.wide(this, 10));
            col.addView(rc, Ui.wide(this, 12));
        }

        // The phones
        col.addView(Ui.text(this, Lang.t("Phones") + " (" + phones.size() + ")", 17, Ui.INK, true), Ui.wide(this, 18));
        if (phones.isEmpty()) {
            LinearLayout how = Ui.box(this);
            how.addView(Ui.text(this, Lang.t("No phones yet"), 16, Ui.INK, true));
            how.addView(Ui.text(this, Lang.t("1. Tap Send code and share it with every phone.\n"
                    + "2. On each phone: open Kindesk → Share & See → See a screen → type the code.\n"
                    + "3. Come back here and tap Ask all phones for control.\n"
                    + "Works best when all phones are the same model and on the same screen."), 13, Ui.MUTED, false),
                    Ui.wide(this, 6));
            col.addView(how, Ui.wide(this, 8));
        } else {
            LinearLayout row = null;
            int perRow = 3;
            for (int i = 0; i < phones.size(); i++) {
                if (i % perRow == 0) {
                    row = new LinearLayout(this);
                    col.addView(row, Ui.wide(this, 10));
                }
                Room.Person p = phones.get(i);
                row.addView(fleetTile(s, p), fleetCell(i % perRow != 0));
            }
            int rest = phones.size() % perRow;
            if (rest != 0) for (int i = rest; i < perRow; i++) row.addView(new View(this), fleetCell(true));
        }

        // Safety
        LinearLayout safe = new LinearLayout(this);
        safe.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(0xFFE8F0FC);
        sg.setCornerRadius(Ui.dp(this, 18));
        safe.setBackground(sg);
        safe.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        safe.addView(new Icon(this, Icon.SHIELD, FLEET_BLUE), new LinearLayout.LayoutParams(Ui.dp(this, 24),
                Ui.dp(this, 24)));
        TextView st = Ui.text(this, Lang.t("Each phone sees a red Stop bar and can end control any time. Banking and "
                + "password screens stay hidden."), 13, 0xFF1C3D78, false);
        st.setPadding(Ui.dp(this, 10), 0, 0, 0);
        safe.addView(st, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(safe, Ui.wide(this, 16));

        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(fleetBar(s, true));
        shownPeopleKey = peopleKey(s);
        shownFleetKey = fleetKey(s);
    }

    private String shownFleetKey = "";

    /** What the Fleet room shows besides people: each phone's app, misses and the last action. */
    private static String fleetKey(MeetingSession s) {
        StringBuilder b = new StringBuilder(s.lastFleetAction).append('|').append(s.smartMirror).append('|')
                .append(s.recordingRecipe).append(s.recipeSteps.size()).append(s.recipeProgress).append('|');
        b.append(s.fleetMiss).append('|');
        for (Map.Entry<Integer, String[]> e : s.fleetStates.entrySet()) {
            b.append(e.getKey()).append('=').append(e.getValue().length > 0 ? e.getValue()[0] : "").append(',');
        }
        return b.toString();
    }

    /** The "Do on all phones" buttons. */
    private void fleetAction(MeetingSession s, int which) {
        switch (which) {
            case 0: {
                EditText box = Ui.input(this, Lang.t("Button name, e.g. Install, Next, Allow"), InputType.TYPE_CLASS_TEXT);
                new AlertDialog.Builder(this)
                        .setTitle(Lang.t("Tap a button on all phones"))
                        .setMessage(Lang.t("Type the words written on the button, as you see them on a phone."))
                        .setView(box)
                        .setNegativeButton(Lang.t("Cancel"), null)
                        .setPositiveButton(Lang.t("Tap on all"), (d, w) -> s.fleetCommandAll("click",
                                box.getText().toString().trim()))
                        .show();
                break;
            }
            case 1: {
                String[] names = {"Play Store", "WhatsApp", "YouTube", "Chrome", "Settings",
                        Lang.t("Other (paste a Play Store link)")};
                String[] pkgs = {"com.android.vending", "com.whatsapp", "com.google.android.youtube", "com.android.chrome",
                        "com.android.settings", null};
                new AlertDialog.Builder(this).setTitle(Lang.t("Open an app on all phones")).setItems(names, (d, w) -> {
                    if (pkgs[w] != null) {
                        s.fleetCommandAll("app", pkgs[w]);
                        return;
                    }
                    EditText box = Ui.input(this, "https://play.google.com/store/apps/details?id=…", InputType.TYPE_CLASS_TEXT
                            | InputType.TYPE_TEXT_VARIATION_URI);
                    new AlertDialog.Builder(this)
                            .setTitle(Lang.t("Play Store link of the app"))
                            .setMessage(Lang.t("Phones that have the app open it; the others open its Play Store page, "
                                    + "where you can tap Install on all."))
                            .setView(box)
                            .setNegativeButton(Lang.t("Cancel"), null)
                            .setPositiveButton(Lang.t("Open on all"), (d2, w2) -> {
                                String t = box.getText().toString().trim();
                                int at = t.indexOf("id=");
                                String id = at >= 0 ? t.substring(at + 3).split("[&?#/ ]")[0] : t;
                                if (id.matches("[A-Za-z0-9_.]{3,}")) s.fleetCommandAll("app", id);
                                else Toast.makeText(this, Lang.t("That is not a Play Store app link."), Toast.LENGTH_LONG).show();
                            })
                            .show();
                }).show();
                break;
            }
            case 2: {
                EditText box = Ui.input(this, "https://", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
                new AlertDialog.Builder(this)
                        .setTitle(Lang.t("Open a link on all phones"))
                        .setView(box)
                        .setNegativeButton(Lang.t("Cancel"), null)
                        .setPositiveButton(Lang.t("Open on all"), (d, w) -> {
                            String u = box.getText().toString().trim();
                            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
                            s.fleetCommandAll("url", u);
                        })
                        .show();
                break;
            }
            case 3: {
                EditText box = Ui.input(this, Lang.t("Text to type"), InputType.TYPE_CLASS_TEXT);
                new AlertDialog.Builder(this)
                        .setTitle(Lang.t("Type on all phones"))
                        .setMessage(Lang.t("First tap the box on the phones (Tap a button, or tap it in a phone's screen)."))
                        .setView(box)
                        .setNegativeButton(Lang.t("Cancel"), null)
                        .setNeutralButton(Lang.t("Type + Enter"), (d, w) -> {
                            s.fleetCommandAll("type", box.getText().toString());
                            s.fleetAll(-1, "enter", "");
                        })
                        .setPositiveButton(Lang.t("Type"), (d, w) -> s.fleetCommandAll("type", box.getText().toString()))
                        .show();
                break;
            }
            case 4:
                s.fleetCommandAll("home", "");
                break;
            default:
                s.fleetCommandAll("back", "");
                break;
        }
    }

    private LinearLayout.LayoutParams fleetCell(boolean gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (gap) lp.leftMargin = Ui.dp(this, 10);
        return lp;
    }

    /** One phone in the grid: its live picture, name and state. Tap to open and control it. */
    private View fleetTile(MeetingSession s, Room.Person p) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFFFFFFF);
        g.setCornerRadius(Ui.dp(this, 16));
        boolean on = s.controlling.contains(p.id);
        g.setStroke(Ui.dp(this, on ? 2 : 1), on ? 0xFF13C2B3 : 0xFFE4E1F2);
        t.setBackground(g);
        t.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 8));
        FrameLayout screen = new FrameLayout(this);
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(0xFF14112E);
        sb.setCornerRadius(Ui.dp(this, 12));
        screen.setBackground(sb);
        screen.setClipToOutline(true);
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap b = s.screens.get(p.id);
        if (b != null) img.setImageBitmap(b);
        tileImages.put(p.id, img);
        screen.addView(img, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        if (b == null) {
            TextView none = Ui.centered(this, p.sharing ? "…" : Lang.t("Not sharing"), 11, 0xFF9C98B5, false);
            screen.addView(none, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
        }
        t.addView(screen, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 150)));
        TextView name = Ui.text(this, p.name, 13, Ui.INK, true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), 0, Ui.dp(this, 4));
        t.addView(name);
        TextView state;
        if (on) {
            Byte a = s.accessTo.get(p.id);
            state = chip(a == null || a == Room.ACCESS_FULL ? "✓ " + Lang.t("Allowed")
                    : Lang.t(MeetingSession.accessName(a)), Ui.LIME, 0xFF000000);
        } else if (s.askedControl.contains(p.id)) {
            state = chip(Lang.t("Asked…"), 0xFFFCEBD9, 0xFF8A4705);
        } else {
            state = chip(Lang.t("Not yet"), 0xFFEDEBF5, 0xFF5E5A78);
        }
        LinearLayout sr = new LinearLayout(this);
        sr.addView(state);
        t.addView(sr);
        String[] fs = s.fleetStates.get(p.id);
        if (fs != null && fs.length > 0 && !fs[0].isEmpty()) {
            TextView app = Ui.text(this, fs[0], 11, Ui.MUTED, false);
            app.setSingleLine(true);
            app.setEllipsize(android.text.TextUtils.TruncateAt.END);
            app.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), 0, 0);
            t.addView(app);
        }
        String miss = s.fleetMiss.get(p.id);
        if (miss != null) {
            TextView mv = Ui.text(this, Lang.t("Not found") + ": " + miss, 11, 0xFFB42318, true);
            mv.setSingleLine(true);
            mv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            mv.setPadding(Ui.dp(this, 2), Ui.dp(this, 2), 0, 0);
            t.addView(mv);
        }
        t.setClickable(true);
        t.setOnClickListener(v -> {
            if (!on && !s.askedControl.contains(p.id)) {
                s.requestControl(p.id);
                Toast.makeText(this, Lang.t("Asked {name}", p.name), Toast.LENGTH_SHORT).show();
                showMeeting();
                return;
            }
            focusId = p.id;
            showFocus(p.id);
        });
        return t;
    }

    /** The phone in a fleet: what is happening to it, in plain words, and a way out. */
    private void showFleetMember(MeetingSession s) {
        fleetReset();
        String boss = "";
        for (Room.Person p : s.people) if (p.host) boss = p.name;
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(fleetHeader(Lang.t("This phone is in a Fleet"),
                boss.isEmpty() ? Lang.t("Someone can ask to control this phone together with other phones.")
                        : Lang.t("{name} runs this Fleet and can ask to control this phone.", boss)));
        startTimer(s);
        LinearLayout card = Ui.box(this);
        card.setElevation(Ui.dp(this, 6));
        if (s.controlledBy >= 0) {
            card.addView(Ui.text(this, Lang.t("{name} is controlling this phone", s.controlledByName == null ? boss
                    : s.controlledByName), 18, 0xFF5B21B6, true));
            card.addView(Ui.text(this, Lang.t("Access") + ": " + Lang.t(MeetingSession.accessName(s.myAccess)), 14,
                    Ui.MUTED, false), Ui.wide(this, 4));
            LinearLayout br = new LinearLayout(this);
            Button change = Ui.button(this, Lang.t("Change access"), false);
            change.setOnClickListener(v -> askChangeAccess(s));
            Button stop = Ui.button(this, Lang.t("Stop control"), true);
            GradientDrawable rb = new GradientDrawable();
            rb.setColor(0xFFE5484D);
            rb.setCornerRadius(Ui.dp(this, 16));
            stop.setBackground(rb);
            stop.setOnClickListener(v -> s.ownerStoppedControl());
            LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            l1.rightMargin = Ui.dp(this, 8);
            br.addView(change, l1);
            br.addView(stop, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(br, Ui.wide(this, 14));
        } else {
            card.addView(Ui.text(this, s.sharing ? Lang.t("Ready. Waiting for the controller…")
                    : Lang.t("Waiting for the controller to ask"), 18, Ui.INK, true));
            card.addView(Ui.text(this, Lang.t("When asked, tap Share and allow. You choose how much they can do."), 14,
                    Ui.MUTED, false), Ui.wide(this, 4));
        }
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(Ui.dp(this, 18), -Ui.dp(this, 36), Ui.dp(this, 18), 0);
        page.addView(card, cardLp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 18));
        LinearLayout tips = Ui.box(this);
        tips.addView(Ui.text(this, Lang.t("Good to know"), 16, Ui.INK, true));
        tips.addView(Ui.text(this, Lang.t("• Keep this phone on the same screen as the others.\n"
                + "• A red Stop bar stays on top while you are controlled.\n"
                + "• Banking, UPI and password screens are never shown or touched.\n"
                + "• Leaving the Fleet ends everything at once."), 13, Ui.MUTED, false), Ui.wide(this, 6));
        col.addView(tips);
        if (!s.trustedForControl()) {
            LinearLayout trust = new LinearLayout(this);
            trust.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable ng = new GradientDrawable();
            ng.setColor(0xFFFCEBD9);
            ng.setCornerRadius(Ui.dp(this, 16));
            trust.setBackground(ng);
            trust.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 14));
            trust.addView(Ui.text(this, Lang.t("The controller can only watch for now"), 15, 0xFF8A4705, true));
            trust.addView(Ui.text(this, Lang.t("Is this a phone of your college, shop or office, and do you know who runs "
                    + "this Fleet? Then trust it for this session. It ends when you leave."), 13, 0xFF8A4705, false),
                    Ui.wide(this, 4));
            Button tb = Ui.button(this, Lang.t("Trust this Fleet"), true);
            tb.setOnClickListener(v -> askTrustFleet());
            trust.addView(tb, Ui.wide(this, 10));
            col.addView(trust, Ui.wide(this, 12));
        } else if (s.fleetTrusted) {
            col.addView(Ui.text(this, "\u2713 " + Lang.t("You trusted this Fleet for this session."), 13, 0xFF5B21B6, true),
                    Ui.wide(this, 12));
        }
        page.addView(col);
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(fleetBar(s, false));
        shownPeopleKey = peopleKey(s);
    }

    private static final int REQUEST_FLEET_TRUST = 52;

    /** Scam warning, then the phone's own screen lock, before a Fleet may ask to tap and type here. */
    private void askTrustFleet() {
        if (MeetingSession.onPhoneCall(this)) {
            Toast.makeText(this, Lang.t("Hang up first"), Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Trust this Fleet?"))
                .setMessage(Lang.t("The person running it can ask to tap and type on this phone; you still tap Allow each "
                        + "time, and banking screens stay hidden.\n\n\u26A0 Never do this because someone on a call asked "
                        + "you to. Only for phones of your college, shop or office."))
                .setNegativeButton(Lang.t("Cancel"), null)
                .setPositiveButton(Lang.t("Trust this Fleet"), (d, w) -> {
                    android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                    Intent i = km == null || !km.isDeviceSecure() ? null : km.createConfirmDeviceCredentialIntent(
                            Lang.t("Trust this Fleet"), Lang.t("Use your fingerprint, PIN or pattern"));
                    if (i == null) onActivityResult(REQUEST_FLEET_TRUST, RESULT_OK, null);
                    else startActivityForResult(i, REQUEST_FLEET_TRUST);
                })
                .show();
    }

    /** Bottom of both fleet screens: talk, chat, and End (controller) or Leave (phone). */
    private View fleetBar(MeetingSession s, boolean controller) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFFFFFFFF);
        bar.setElevation(Ui.dp(this, 10));
        bar.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        bar.addView(lightControl(s.micOn ? Icon.MIC : Icon.MIC_OFF, s.micOn ? Ui.SOFT : 0xFFFFE1E2,
                s.micOn ? Ui.VIOLET : 0xFFE5484D, Lang.t(s.micOn ? "Mute" : "Talk"), 0, v -> {
                    toggleMic();
                    showMeeting();
                }));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.leftMargin = Ui.dp(this, 10);
        bar.addView(lightControl(Icon.CHAT, Ui.SOFT, Ui.VIOLET, Lang.t("Chat"), s.unreadChat,
                v -> openPanel(MeetingExtras.CHAT)), gap);
        Button end = Ui.button(this, Lang.t(controller ? "End Fleet" : "Leave Fleet"), true);
        GradientDrawable eb = new GradientDrawable();
        eb.setColor(0xFFE5484D);
        eb.setCornerRadius(Ui.dp(this, 18));
        end.setBackground(eb);
        end.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(Lang.t(controller ? "End Fleet?" : "Leave Fleet?"))
                .setMessage(Lang.t(controller ? "Control of every phone stops and they are disconnected."
                        : "Control of this phone stops at once."))
                .setPositiveButton(Lang.t(controller ? "End Fleet" : "Leave Fleet"), (d, w) -> {
                    s.ui = null;
                    s.leave();
                    focusId = -1;
                    panel = null;
                    finish();
                })
                .setNegativeButton(Lang.t("Cancel"), null)
                .show());
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f);
        ml.leftMargin = Ui.dp(this, 14);
        bar.addView(end, ml);
        return bar;
    }

    private static boolean isShareRoom(MeetingSession s) {
        return "Sharing my screen".equals(s.mode) || "Getting help".equals(s.mode);
    }

    private void showShareRoom(MeetingSession s) {
        boolean help = "Getting help".equals(s.mode);
        root.removeAllViews();
        root.setBackgroundColor(Ui.PAPER);
        Ui.fitSystemBars(this, Ui.VIOLET);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        barHolder = null;
        admitHolder = null;
        countView = null;
        captionView = null;
        tileImages.clear();
        tileOverlays.clear();
        tileCameras.clear();

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.PAPER);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // Purple header with LIVE and the timer
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(Ui.VIOLET);
        float hr = Ui.dp(this, 32);
        hb.setCornerRadii(new float[]{0, 0, 0, 0, hr, hr, hr, hr});
        head.setBackground(hb);
        head.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 52));
        LinearLayout live = new LinearLayout(this);
        live.setGravity(Gravity.CENTER_VERTICAL);
        TextView pill = Ui.text(this, s.sharing ? "\u25CF  " + Lang.t("LIVE") : Lang.t("Not sharing yet"), 12,
                0xFFFFFFFF, true);
        GradientDrawable pb = new GradientDrawable();
        pb.setColor(s.sharing ? 0xFFE5484D : 0x33FFFFFF);
        pb.setCornerRadius(Ui.dp(this, 12));
        pill.setBackground(pb);
        pill.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        live.addView(pill);
        timerView = Ui.text(this, "00:00", 14, Ui.PALE, true);
        timerView.setPadding(Ui.dp(this, 10), 0, 0, 0);
        live.addView(timerView);
        head.addView(live);
        head.addView(Ui.text(this, help ? Lang.t("Getting help") : Lang.t("Sharing your screen"), 26, 0xFFFFFFFF, true),
                Ui.wide(this, 14));
        head.addView(Ui.text(this, help
                ? Lang.t("Your helper can see your screen. They can control it only after you tap Allow.")
                : Lang.t("Anyone with this code can watch your screen. Only send it to people you trust."),
                14, Ui.PALE, false), Ui.wide(this, 4));
        page.addView(head);
        startTimer(s);

        // Code card
        LinearLayout codeCard = Ui.box(this);
        codeCard.setElevation(Ui.dp(this, 6));
        codeCard.addView(Ui.text(this, Lang.t("Your code"), 13, Ui.MUTED, true));
        TextView code = Ui.text(this, s.code, 30, Ui.INK, true);
        code.setLetterSpacing(0.08f);
        code.setTextIsSelectable(true);
        codeCard.addView(code, Ui.wide(this, 4));
        LinearLayout cb = new LinearLayout(this);
        Button send = Ui.button(this, Lang.t("Send link"), true);
        send.setOnClickListener(v -> shareInvite(s));
        Button copy = Ui.button(this, Lang.t("Copy code"), false);
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("Kindesk code", s.code));
            Toast.makeText(this, Lang.t("Code copied"), Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        c1.rightMargin = Ui.dp(this, 8);
        cb.addView(send, c1);
        cb.addView(copy, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        codeCard.addView(cb, Ui.wide(this, 14));
        LinearLayout.LayoutParams ccl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        ccl.setMargins(Ui.dp(this, 18), -Ui.dp(this, 36), Ui.dp(this, 18), 0);
        page.addView(codeCard, ccl);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 18));
        page.addView(col);

        // Someone is controlling this phone
        if (s.controlledBy >= 0) {
            LinearLayout ctl = new LinearLayout(this);
            ctl.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xFFFFF4E5);
            g.setCornerRadius(Ui.dp(this, 18));
            g.setStroke(Ui.dp(this, 1), 0xFFF5C27A);
            ctl.setBackground(g);
            ctl.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
            ctl.addView(Ui.text(this, Lang.t("{name} is controlling this phone", s.controlledByName == null ? ""
                    : s.controlledByName), 16, 0xFF6B3A06, true));
            ctl.addView(Ui.text(this, Lang.t("Stop at any time. The red bar at the top of your screen does the same."),
                    13, 0xFF6B3A06, false), Ui.wide(this, 2));
            LinearLayout acc = new LinearLayout(this);
            acc.setGravity(Gravity.CENTER_VERTICAL);
            acc.addView(Ui.text(this, Lang.t("Access") + ": " + Lang.t(MeetingSession.accessName(s.myAccess)), 14,
                    0xFF6B3A06, true), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView change = Ui.centered(this, Lang.t("Change"), 14, Ui.VIOLET, true);
            change.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
            GradientDrawable cg = new GradientDrawable();
            cg.setColor(0xFFFFFFFF);
            cg.setCornerRadius(Ui.dp(this, 99));
            change.setBackground(cg);
            change.setOnClickListener(v -> askChangeAccess(s));
            acc.addView(change);
            ctl.addView(acc, Ui.wide(this, 10));
            Button stopCtl = Ui.button(this, Lang.t("Stop control"), true);
            GradientDrawable sb = new GradientDrawable();
            sb.setColor(0xFFE5484D);
            sb.setCornerRadius(Ui.dp(this, 16));
            stopCtl.setBackground(sb);
            stopCtl.setOnClickListener(v -> s.ownerStoppedControl());
            ctl.addView(stopCtl, Ui.wide(this, 12));
            col.addView(ctl, Ui.wide(this, 4));
        }

        // Kindesk Tools: Guide maker
        if (!help && s.sharing && Tools.on(this, Tools.GUIDE)) {
            LinearLayout g = Ui.box(this);
            g.addView(Ui.text(this, Lang.t("Guide maker"), 16, Ui.INK, true));
            if (s.guideRecording) {
                g.addView(Ui.text(this, Lang.t("Recording: {name} steps so far. Go to your app and do the steps slowly; "
                        + "each new screen is kept by itself.", String.valueOf(s.guideShots.size())), 13, Ui.MUTED,
                        false), Ui.wide(this, 4));
                LinearLayout gr = new LinearLayout(this);
                Button cancel = Ui.button(this, Lang.t("Cancel"), false);
                cancel.setOnClickListener(v -> {
                    s.guideRecording = false;
                    s.guideShots.clear();
                    showMeeting();
                });
                Button done = Ui.button(this, Lang.t("Finish and share"), true);
                done.setOnClickListener(v -> finishGuide(s));
                LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                l1.rightMargin = Ui.dp(this, 8);
                gr.addView(cancel, l1);
                gr.addView(done, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f));
                g.addView(gr, Ui.wide(this, 10));
            } else {
                g.addView(Ui.text(this, Lang.t("Show something once; get step-by-step pictures to send to many people."), 13,
                        Ui.MUTED, false), Ui.wide(this, 4));
                Button start = Ui.button(this, Lang.t("Start a guide"), false);
                start.setOnClickListener(v -> {
                    s.startGuide();
                    Toast.makeText(this, Lang.t("Guide started. Open your app and do the steps."), Toast.LENGTH_LONG).show();
                    showMeeting();
                });
                g.addView(start, Ui.wide(this, 10));
            }
            col.addView(g, Ui.wide(this, 12));
        }

        // Who is watching
        LinearLayout who = Ui.box(this);
        int watching = 0;
        for (Room.Person p : s.people) if (p.id != s.myId) watching++;
        who.addView(Ui.text(this, Lang.t(help ? "Your helper" : "Who's watching") + (watching > 0 ? " (" + watching + ")" : ""),
                17, Ui.INK, true));
        if (watching == 0) {
            who.addView(Ui.text(this, help ? Lang.t("Waiting for your helper to join with the code…")
                    : Lang.t("Nobody yet. Send the code or the link to someone you trust."), 14, Ui.MUTED, false),
                    Ui.wide(this, 6));
        }
        for (Room.Person p : s.people) {
            if (p.id == s.myId) continue;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            int[] colr = TILE_COLORS[Math.floorMod(p.id, TILE_COLORS.length)];
            TextView av = Ui.centered(this, initial(p.name), 16, colr[1], true);
            GradientDrawable ab = new GradientDrawable();
            ab.setShape(GradientDrawable.OVAL);
            ab.setColor(colr[0]);
            av.setBackground(ab);
            r.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            tx.setPadding(Ui.dp(this, 12), 0, 0, 0);
            tx.addView(Ui.text(this, p.name, 15, Ui.INK, true));
            String kind = Room.KIND_WINDOWS.equals(p.kind) ? Lang.t("on a computer")
                    : Room.KIND_WEB.equals(p.kind) ? Lang.t("in a browser") : Lang.t("on a phone");
            boolean ctrl = p.id == s.controlledBy;
            tx.addView(Ui.text(this, ctrl ? Lang.t("Controlling") : Lang.t("Watching") + " · " + kind, 12,
                    ctrl ? 0xFFB85F06 : Ui.MUTED, ctrl));
            r.addView(tx, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            r.addView(new Icon(this, p.micOn ? Icon.MIC : Icon.MIC_OFF, p.micOn ? Ui.VIOLET : 0xFF9C98B5),
                    new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
            who.addView(r, Ui.wide(this, 12));
        }
        col.addView(who, Ui.wide(this, 12));

        // Safety
        LinearLayout safe = new LinearLayout(this);
        safe.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(0xFFF4F0FF);
        sg.setCornerRadius(Ui.dp(this, 18));
        safe.setBackground(sg);
        safe.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        safe.addView(new Icon(this, Icon.SHIELD, 0xFF0E7C6F), new LinearLayout.LayoutParams(Ui.dp(this, 24),
                Ui.dp(this, 24)));
        TextView st = Ui.text(this, Lang.t("Banking, UPI and password screens are hidden from viewers automatically."),
                13, 0xFF2B5751, false);
        st.setPadding(Ui.dp(this, 10), 0, 0, 0);
        safe.addView(st, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(safe, Ui.wide(this, 12));

        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom: talk, chat, stop
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFFFFFFFF);
        bar.setElevation(Ui.dp(this, 10));
        bar.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        bar.addView(lightControl(s.micOn ? Icon.MIC : Icon.MIC_OFF, s.micOn ? Ui.SOFT : 0xFFFFE1E2,
                s.micOn ? Ui.VIOLET : 0xFFE5484D, Lang.t(s.micOn ? "Mute" : "Talk"), 0, v -> {
                    toggleMic();
                    showMeeting();
                }));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.leftMargin = Ui.dp(this, 10);
        bar.addView(lightControl(Icon.CHAT, Ui.SOFT, Ui.VIOLET, Lang.t("Chat"), s.unreadChat,
                v -> openPanel(MeetingExtras.CHAT)), gap);
        Button main;
        if (s.sharing) {
            main = Ui.button(this, Lang.t(help ? "End help" : "Stop sharing"), true);
            GradientDrawable mb = new GradientDrawable();
            mb.setColor(0xFFE5484D);
            mb.setCornerRadius(Ui.dp(this, 18));
            main.setBackground(mb);
            main.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle(Lang.t(help ? "End help?" : "Stop sharing?"))
                    .setMessage(Lang.t("Everyone watching will be disconnected."))
                    .setPositiveButton(Lang.t(help ? "End help" : "Stop sharing"), (d, w) -> {
                        s.ui = null;
                        s.leave();
                        focusId = -1;
                        panel = null;
                        finish();
                    })
                    .setNegativeButton(Lang.t("Cancel"), null)
                    .show());
        } else {
            main = Ui.button(this, Lang.t("Start sharing"), true);
            main.setOnClickListener(v -> toggleShare());
        }
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f);
        ml.leftMargin = Ui.dp(this, 14);
        bar.addView(main, ml);
        root.addView(bar);
        shownPeopleKey = peopleKey(s);
    }

    private View lightControl(int icon, int bg, int fg, String label, int badge, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout f = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(bg);
        View circle = new View(this);
        circle.setBackground(g);
        f.addView(circle, new FrameLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46), Gravity.CENTER));
        f.addView(new Icon(this, icon, fg), new FrameLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22),
                Gravity.CENTER));
        if (badge > 0) {
            TextView b = Ui.centered(this, String.valueOf(Math.min(badge, 99)), 10, 0xFFFFFFFF, true);
            GradientDrawable bb = new GradientDrawable();
            bb.setShape(GradientDrawable.OVAL);
            bb.setColor(0xFFE5484D);
            b.setBackground(bb);
            f.addView(b, new FrameLayout.LayoutParams(Ui.dp(this, 17), Ui.dp(this, 17), Gravity.TOP | Gravity.END));
        }
        c.addView(f, new LinearLayout.LayoutParams(Ui.dp(this, 50), Ui.dp(this, 48)));
        c.addView(Ui.centered(this, label, 11, Ui.MUTED, false));
        c.setClickable(true);
        c.setContentDescription(label);
        c.setOnClickListener(click);
        return c;
    }

    /** Shown while the host has not let this person in yet (like a lobby). */
    private void showWaiting(MeetingSession s) {
        root.removeAllViews();
        root.setBackgroundColor(Ui.INK);
        LinearLayout col = Ui.column(this);
        col.setBackgroundColor(Ui.INK);
        col.setGravity(Gravity.CENTER);
        TextView av = Ui.centered(this, initial(s.myName), 34, 0xFF3B1E00, true);
        GradientDrawable ab = new GradientDrawable();
        ab.setShape(GradientDrawable.OVAL);
        ab.setColor(0xFFFFB36B);
        av.setBackground(ab);
        col.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 96)));
        col.addView(Ui.centered(this, Lang.t("Asking to join…"), 24, Ui.PAPER, true), Ui.wide(this, 22));
        col.addView(Ui.centered(this, Lang.t("You'll join the meeting when the host lets you in."), 15, 0xFFC9C5E8,
                false), Ui.wide(this, 8));
        android.widget.ProgressBar spin = new android.widget.ProgressBar(this);
        col.addView(spin, Ui.wide(this, 22));
        Button leave = Ui.button(this, Lang.t("Cancel"), false);
        leave.setOnClickListener(v -> {
            s.ui = null;
            s.leave();
            showSetup();
        });
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(this, 200), LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(this, 28);
        col.addView(leave, llp);
        root.addView(col, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private static String initial(String name) {
        String n = name == null ? "" : name.trim();
        return n.isEmpty() ? "?" : n.substring(0, n.offsetByCodePoints(0, 1)).toUpperCase();
    }

    private static final int[][] TILE_COLORS = {
            {0xFFFFB36B, 0xFF3B1E00}, {0xFF7FE7DC, 0xFF053A35}, {0xFFFFE08A, 0xFF3A2C00},
            {0xFFB9C8FF, 0xFF0E2266}, {0xFFFFB3C7, 0xFF4A0B1E}, {0xFFC6F0A0, 0xFF1F3A05},
    };

    /** The bar at the top of a meeting. */
    private View topBar(MeetingSession s) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 14);
        wrap.setPadding(pad + Ui.dp(this, 2), pad, pad, Ui.dp(this, 8));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        String title = s.mode.isEmpty() ? Lang.t("Meeting") : Lang.t(s.mode);
        TextView tv = Ui.text(this, title, 18, Ui.PAPER, true);
        t.addView(tv);
        LinearLayout sub = new LinearLayout(this);
        sub.setGravity(Gravity.CENTER_VERTICAL);
        TextView lock = Ui.text(this, "\u25CF", 10, Ui.TEAL, false);
        sub.addView(lock);
        timerView = Ui.text(this, "00:00", 13, 0xFFC9C5E8, false);
        timerView.setPadding(Ui.dp(this, 6), 0, 0, 0);
        sub.addView(timerView);
        countView = Ui.text(this, "", 13, 0xFFC9C5E8, false);
        countView.setPadding(Ui.dp(this, 8), 0, 0, 0);
        sub.addView(countView);
        netChip = Ui.text(this, "", 12, 0xFFFFD166, true);
        netChip.setPadding(Ui.dp(this, 8), 0, 0, 0);
        netChip.setMaxLines(1);
        sub.addView(netChip);
        updateNetChip(s);
        t.addView(sub);
        bar.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(roundIcon(Icon.LINK, 0, v -> shareInvite(s), Lang.t("Invite people")));
        int waitingN = s.amMod() ? s.waitList.size() : 0;
        View ppl = roundIcon(Icon.PEOPLE, waitingN, v -> openPanel(MeetingExtras.PEOPLE), Lang.t("People"));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = Ui.dp(this, 8);
        bar.addView(ppl, plp);
        wrap.addView(bar);

        List<String> chips = new java.util.ArrayList<>();
        if (s.recording()) chips.add("\u25CF REC");
        if (s.webinar()) chips.add(Lang.t("Webinar"));
        if (s.notesBeingTaken()) chips.add(Lang.t("Notes on"));
        if (s.flag(Room.F_WAITING_ROOM) && s.amMod()) chips.add(Lang.t("Waiting room on"));
        if (s.roomCount() > 0) chips.add(s.myRoom == 0 ? Lang.t("Main room") : Lang.t("Breakout room") + " " + s.myRoom);
        if (s.isHost && !s.internetStatus.isEmpty()) chips.add(s.internetStatus);
        if (!chips.isEmpty()) {
            LinearLayout cr = new LinearLayout(this);
            for (String c : chips) {
                TextView ch = Ui.text(this, c, 12, c.startsWith("\u25CF") ? 0xFFFF8080 : 0xFFC9C5E8, true);
                GradientDrawable g = new GradientDrawable();
                g.setColor(0xFF221D4A);
                g.setCornerRadius(Ui.dp(this, 10));
                ch.setBackground(g);
                ch.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
                ch.setMaxLines(1);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = Ui.dp(this, 6);
                cr.addView(ch, clp);
            }
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(cr);
            wrap.addView(hs, Ui.wide(this, 8));
        }
        return wrap;
    }

    private View roundIcon(int kind, int badge, View.OnClickListener click, String desc) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xFF2A2458);
        View circle = new View(this);
        circle.setBackground(g);
        f.addView(circle, new FrameLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42), Gravity.CENTER));
        f.addView(new Icon(this, kind, Ui.PAPER), new FrameLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20),
                Gravity.CENTER));
        if (badge > 0) {
            TextView b = Ui.centered(this, String.valueOf(badge), 11, 0xFFFFFFFF, true);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(0xFFE5484D);
            b.setBackground(bg);
            f.addView(b, new FrameLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18), Gravity.TOP | Gravity.END));
        }
        f.setContentDescription(desc);
        f.setClickable(true);
        f.setOnClickListener(click);
        f.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
        return f;
    }

    /** Host and co-hosts: a card for each person asking to join, with Admit and Deny (like Meet and Zoom). */
    private void renderAdmit(MeetingSession s) {
        if (admitHolder == null) return;
        admitHolder.removeAllViews();
        if (!s.amMod() || s.waitList.isEmpty()) return;
        List<Room.Waiting> list = s.waitList;
        Room.Waiting w = list.get(list.size() - 1);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFFFFFFF);
        g.setCornerRadius(Ui.dp(this, 18));
        card.setBackground(g);
        card.setElevation(Ui.dp(this, 6));
        int p = Ui.dp(this, 14);
        card.setPadding(p, p, p, p);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView av = Ui.centered(this, initial(w.name), 16, 0xFF3B1E00, true);
        GradientDrawable ab = new GradientDrawable();
        ab.setShape(GradientDrawable.OVAL);
        ab.setColor(0xFFFFB36B);
        av.setBackground(ab);
        top.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(Ui.dp(this, 12), 0, 0, 0);
        tx.addView(Ui.text(this, Lang.t("{name} wants to join", w.name), 16, Ui.INK, true));
        tx.addView(Ui.text(this, list.size() > 1 ? Lang.t("Waiting") + ": " + list.size()
                : Lang.t("In the waiting room"), 13, Ui.MUTED, false));
        top.addView(tx, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(top);
        LinearLayout btns = new LinearLayout(this);
        Button deny = Ui.button(this, Lang.t("Deny"), false);
        deny.setOnClickListener(v -> s.host(Room.HC_DENY, w.id, true));
        Button admit = Ui.button(this, Lang.t("Admit"), true);
        admit.setOnClickListener(v -> s.host(Room.HC_ADMIT, w.id, true));
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = Ui.dp(this, 8);
        btns.addView(deny, l1);
        btns.addView(admit, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (list.size() > 1) {
            Button all = Ui.button(this, Lang.t("Admit all"), true);
            all.setOnClickListener(v -> s.host(Room.HC_ADMIT_ALL, -1, true));
            LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            l3.leftMargin = Ui.dp(this, 8);
            btns.addView(all, l3);
        }
        card.addView(btns, Ui.wide(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 6));
        admitHolder.addView(card, lp);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            MeetingSession s = MeetingSession.current;
            if (s == null || timerView == null || !timerView.isAttachedToWindow()) return;
            long sec = (System.currentTimeMillis() - s.startedAt) / 1000;
            timerView.setText(sec >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", sec / 3600,
                    sec / 60 % 60, sec % 60) : String.format(java.util.Locale.ROOT, "%02d:%02d", sec / 60, sec % 60));
            updateNetChip(s);
            timerView.postDelayed(this, 1000);
        }
    };

    private TextView netChip;

    /** A small yellow note in the top bar: weak network, data saver, or paused for a phone call. */
    private void updateNetChip(MeetingSession s) {
        if (netChip == null || s == null) return;
        String t = "";
        if (s.pausedForCall) t = "\u260E " + Lang.t("On a phone call · mic paused");
        else if (s.dataSaver) t = "\u25BC " + Lang.t("Data saver");
        else if (s.netLevel() == 2) t = "\u25BC " + Lang.t("Weak network · saving data");
        netChip.setText(t);
        netChip.setVisibility(t.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ------------------------------------------------------------------ picture-in-picture (small window over other apps)

    private ImageView pipView;
    private TextView pipLabel;

    /** When Kindesk itself opens something (file picker, share-screen question, settings), no small window. */
    private long selfLaunchAt;

    @Override
    public void startActivityForResult(Intent intent, int requestCode, Bundle options) {
        selfLaunchAt = System.currentTimeMillis();
        super.startActivityForResult(intent, requestCode, options);
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (System.currentTimeMillis() - selfLaunchAt < 2000) return;
        MeetingSession s = MeetingSession.current;
        // Not while sharing my screen or being helped: the small window would cover what others need to see.
        if (s == null || remoteMode || s.sharing || s.controlledBy >= 0 || s.fleetGap > 0 || returnAfterAnswer) return;
        if (Build.VERSION.SDK_INT < 26
                || !getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return;
        try {
            enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder()
                    .setAspectRatio(new android.util.Rational(3, 4)).build());
        } catch (RuntimeException ignored) {
            // This phone doesn't allow it.
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, android.content.res.Configuration config) {
        super.onPictureInPictureModeChanged(inPip, config);
        MeetingSession s = MeetingSession.current;
        if (inPip) {
            panel = null;
            root.removeAllViews();
            FrameLayout f = new FrameLayout(this);
            f.setBackgroundColor(Ui.INK);
            pipView = new ImageView(this);
            pipView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            f.addView(pipView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            pipLabel = Ui.text(this, "", 11, Ui.PAPER, true);
            pipLabel.setShadowLayer(4, 0, 1, 0xFF000000);
            pipLabel.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 4));
            f.addView(pipLabel, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START));
            root.addView(f, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.MATCH_PARENT));
            updatePip(s);
        } else {
            pipView = null;
            pipLabel = null;
            if (s != null) {
                shownPeopleKey = "";
                showMeeting();
            }
        }
    }

    /** Who the small window shows: the person I picked, else whoever shares, else whoever talks. */
    private void updatePip(MeetingSession s) {
        if (pipView == null || s == null) return;
        int pick = -1;
        if (focusId >= 0 && focusId != s.myId) pick = focusId;
        if (pick < 0) for (Integer id : s.screens.keySet()) if (id != s.myId) { pick = id; break; }
        if (pick < 0) for (Integer id : s.speaking) if (id != s.myId && s.cameras.containsKey(id)) { pick = id; break; }
        if (pick < 0) for (Integer id : s.cameras.keySet()) if (id != s.myId) { pick = id; break; }
        Bitmap b = pick < 0 ? null : s.screens.get(pick) != null ? s.screens.get(pick) : s.cameras.get(pick);
        if (b != null) pipView.setImageBitmap(b);
        Room.Person p = pick < 0 ? null : s.person(pick);
        pipLabel.setText(p != null ? p.name : Lang.t("Kindesk meeting") + " · " + s.people.size());
    }

    private void startTimer(MeetingSession s) {
        if (timerView == null) return;
        timerView.removeCallbacks(tick);
        timerView.post(tick);
    }

    private FrameLayout tile(MeetingSession s, Room.Person p, boolean big) {
        FrameLayout tile = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(this, 18));
        bg.setColor(0xFF221D4A);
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
            int[] col = TILE_COLORS[Math.floorMod(p.id, TILE_COLORS.length)];
            TextView initials = Ui.centered(this, p.sharing ? "…" : initial(p.name), big ? 44 : 30, col[1], true);
            GradientDrawable ib = new GradientDrawable();
            ib.setShape(GradientDrawable.OVAL);
            ib.setColor(col[0]);
            initials.setBackground(ib);
            int sz = Ui.dp(this, big ? 120 : 76);
            tile.addView(initials, new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER));
            if (big) focusOverlay = initials;
            else tileOverlays.put(p.id, initials);
        }

        // Name chip: mic state, name, host and hand
        LinearLayout chip = new LinearLayout(this);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(0xB3000000);
        cb.setCornerRadius(Ui.dp(this, 10));
        chip.setBackground(cb);
        int np = Ui.dp(this, 7);
        chip.setPadding(np, np / 2, np + Ui.dp(this, 2), np / 2);
        chip.addView(new Icon(this, p.micOn ? Icon.MIC : Icon.MIC_OFF, p.micOn ? 0xFFFFFFFF : 0xFFFF6B6B),
                new LinearLayout.LayoutParams(Ui.dp(this, 14), Ui.dp(this, 14)));
        String label = p.name + (p.id == s.myId ? " (" + Lang.t("You") + ")" : "")
                + (p.host ? " · " + Lang.t("Host") : p.role().isEmpty() ? "" : " · " + p.role())
                + (p.sharing ? " · " + Lang.t("Presenting") : "");
        TextView name = Ui.text(this, label, 12, Ui.PAPER, true);
        name.setMaxLines(1);
        name.setPadding(Ui.dp(this, 5), 0, 0, 0);
        chip.addView(name);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        nlp.leftMargin = np;
        nlp.bottomMargin = np;
        nlp.rightMargin = np;
        tile.addView(chip, nlp);
        if (p.hand) {
            FrameLayout hb = new FrameLayout(this);
            GradientDrawable hg = new GradientDrawable();
            hg.setShape(GradientDrawable.OVAL);
            hg.setColor(0xFFFFD166);
            hb.setBackground(hg);
            hb.addView(new Icon(this, Icon.HAND, 0xFF3A2C00), new FrameLayout.LayoutParams(Ui.dp(this, 18),
                    Ui.dp(this, 18), Gravity.CENTER));
            FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32),
                    Gravity.TOP | Gravity.START);
            hlp.leftMargin = np;
            hlp.topMargin = np;
            tile.addView(hb, hlp);
        }

        if (!big) tile.setOnClickListener(v -> showFocus(p.id));
        return tile;
    }

    private LinearLayout bottomBar(MeetingSession s) {
        barHolder = new LinearLayout(this);
        barHolder.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF0F0C24);
        float r = Ui.dp(this, 24);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        barHolder.setBackground(g);
        int pad = Ui.dp(this, 8);
        barHolder.setPadding(pad, Ui.dp(this, 12), pad, Ui.dp(this, 10));
        fillBar(s);
        return barHolder;
    }

    private void fillBar(MeetingSession s) {
        if (barHolder == null) return;
        barHolder.removeAllViews();
        int red = 0xFFE5484D;
        int dark = 0xFF2A2458;
        barHolder.addView(control(s.micOn ? Icon.MIC : Icon.MIC_OFF, s.micOn ? dark : red,
                Lang.t(s.micOn ? "Mute" : "Unmute"), 0, v -> toggleMic()), ctlLp());
        barHolder.addView(control(s.cameraOn ? Icon.VIDEO : Icon.CAM_OFF, s.cameraOn ? dark : red,
                Lang.t(s.cameraOn ? "Stop video" : "Start video"), 0, v -> toggleCamera()), ctlLp());
        barHolder.addView(control(Icon.SHARE, s.sharing ? Ui.VIOLET : dark,
                Lang.t(s.sharing ? "Stop share" : "Share"), 0, v -> toggleShare()), ctlLp());
        int route = AudioRoute.current();
        barHolder.addView(control(AudioRoute.icon(route), route == AudioRoute.SPEAKER ? Ui.VIOLET : dark,
                Lang.t(AudioRoute.name(route)), 0, v -> chooseAudio()), ctlLp());
        barHolder.addView(control(Icon.CHAT, dark, Lang.t("Chat"), s.unreadChat,
                v -> openPanel(MeetingExtras.CHAT)), ctlLp());
        barHolder.addView(control(Icon.MORE, dark, Lang.t("More"), 0,
                v -> MeetingExtras.showMore(this, s)), ctlLp());
        barHolder.addView(control(Icon.END_CALL, red, Lang.t(s.isHost ? "End" : "Leave"), 0, v -> confirmLeave()),
                ctlLp());
    }

    /**
     * Like a WhatsApp call: with no earbuds, one tap switches Speaker and Phone; with earbuds connected,
     * a short list to pick Speaker, Phone, Bluetooth or Earphones.
     */
    void chooseAudio() {
        java.util.List<Integer> av = AudioRoute.available(this);
        int now = AudioRoute.current();
        if (av.size() <= 2) {
            int next = now == AudioRoute.SPEAKER ? AudioRoute.EARPIECE : AudioRoute.SPEAKER;
            AudioRoute.set(this, next);
            Toast.makeText(this, Lang.t(next == AudioRoute.SPEAKER ? "Sound on loudspeaker" : "Sound on phone earpiece"),
                    Toast.LENGTH_SHORT).show();
            refresh();
            return;
        }
        String[] names = new String[av.size()];
        for (int i = 0; i < av.size(); i++) {
            int r = av.get(i);
            String dev = r == AudioRoute.BLUETOOTH || r == AudioRoute.WIRED ? AudioRoute.deviceName(this, r) : null;
            names[i] = (r == now ? "\u2713  " : "     ") + Lang.t(AudioRoute.name(r)) + (dev != null ? " · " + dev : "");
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("Play sound on"))
                .setItems(names, (d, w) -> {
                    AudioRoute.set(this, av.get(w));
                    refresh();
                })
                .show();
    }

    private LinearLayout.LayoutParams ctlLp() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    /** One round control with a small label under it. */
    private View control(int icon, int bg, String label, int badge, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout f = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(bg);
        View circle = new View(this);
        circle.setBackground(g);
        f.addView(circle, new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.CENTER));
        int fg = bg == 0xFFFFD166 ? 0xFF3A2C00 : 0xFFFFFFFF;
        f.addView(new Icon(this, icon, fg), new FrameLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22),
                Gravity.CENTER));
        if (badge > 0) {
            TextView b = Ui.centered(this, String.valueOf(Math.min(badge, 99)), 10, 0xFFFFFFFF, true);
            GradientDrawable bb = new GradientDrawable();
            bb.setShape(GradientDrawable.OVAL);
            bb.setColor(0xFFE5484D);
            b.setBackground(bb);
            f.addView(b, new FrameLayout.LayoutParams(Ui.dp(this, 17), Ui.dp(this, 17), Gravity.TOP | Gravity.END));
        }
        c.addView(f, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 46)));
        TextView t = Ui.centered(this, label, 10, 0xFFC9C5E8, false);
        t.setMaxLines(1);
        t.setPadding(0, Ui.dp(this, 3), 0, 0);
        c.addView(t);
        c.setClickable(true);
        c.setContentDescription(label);
        c.setOnClickListener(click);
        return c;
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
        if (p.isPhone() && p.sharing && p.id != s.myId) {
            showRemote(s, p);
            return;
        }
        leaveRemoteMode();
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
        pointerView = null;
        if (p.sharing && focusImage != null) addPointerLayer(big, focusImage, p.id, p.isPhone());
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
        Byte level = s.accessTo.get(p.id);
        String how = level != null && level != Room.ACCESS_FULL ? "\n" + Lang.t(MeetingSession.accessName(level))
                : p.isPhone() ? (s.mirrorAll && s.controlling.size() > 1
                ? "\nSame tap on all " + s.controlling.size() + " phones" : "\nTap, swipe and type") : "\nTap the screen to click";
        focusTitle.setText(p.name + (inControl ? how : ""));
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

    /** True while this screen is in front (the Allow question must be seen, not hidden behind another app). */
    static volatile boolean inFront;
    /** Kindesk was brought to the front only to ask Allow: go back to the person's app after they answer. */
    static volatile boolean returnAfterAnswer;

    @Override
    protected void onPause() {
        super.onPause();
        inFront = false;
    }

    private void backToTheirApp() {
        if (returnAfterAnswer) {
            returnAfterAnswer = false;
            moveTaskToBack(true);
        }
    }

    // ------------------------------------------------------------------ full-screen remote view (like AnyDesk)

    private boolean remoteMode;
    private View remoteWait;
    private TextView remoteWaitTitle;
    private TextView remoteWaitSub;

    /** What the helper sees while waiting: each step on the other phone, in plain words. */
    private void waitText(MeetingSession s, Room.Person p) {
        if (remoteWaitTitle == null) return;
        Byte st = s.controlState.get(p.id);
        boolean asked = s.askedControl.contains(p.id);
        String t;
        String sub;
        if (st == null) {
            t = asked ? Lang.t("Asking {name}…", p.name) : Lang.t("Tap Ask to control", p.name);
            sub = asked ? Lang.t("A window opens on their phone.") : Lang.t("You can see the screen now. Taps work after they allow.");
        } else if (st == Room.CS_CHOOSING) {
            t = Lang.t("{name} is choosing…", p.name);
            sub = Lang.t("Tell them: keep \"Let them control my phone\" and tap Allow control.");
        } else if (st == Room.CS_SETUP) {
            t = Lang.t("{name} is switching on remote help", p.name);
            sub = Lang.t("One time on their phone: Settings \u2192 Installed apps \u2192 Kindesk remote help \u2192 On. "
                    + "If it says \"Restricted setting\", they first allow it on the Kindesk app page (\u22EE menu).");
        } else if (st == Room.CS_SHARING) {
            t = Lang.t("{name} is starting screen sharing", p.name);
            sub = Lang.t("Tell them: choose \"Entire screen\" if asked, then tap Start now.");
        } else if (st == Room.CS_CALL) {
            t = Lang.t("{name} is on a phone call", p.name);
            sub = Lang.t("For safety, Allow works after the call ends. Talk inside Kindesk instead.");
        } else if (st == Room.CS_NO_SHARE) {
            t = Lang.t("{name} did not start sharing", p.name);
            sub = Lang.t("Ask again and tell them to tap Start now.");
        } else if (st == Room.CS_STOPPED) {
            t = Lang.t("Taps are not reaching {name}'s phone", p.name);
            sub = Lang.t("Their phone stopped Kindesk remote help. They see the fix now: switch it OFF and ON again in "
                    + "Settings, and allow Kindesk in Battery settings.");
        } else if (st == Room.CS_PRIVATE) {
            t = Lang.t("Private screen on {name}'s phone", p.name);
            sub = Lang.t("A banking, UPI or password screen is open, so taps are paused. They can go back.");
        } else if (st == Room.CS_SECURE) {
            t = Lang.t("Security screen on {name}'s computer", p.name);
            sub = Lang.t("A Windows Yes/No prompt, lock screen or password box is open. No app can see or click it. "
                    + "Ask them to click Yes or unlock.");
        } else if (st == Room.CS_AWAY) {
            t = Lang.t("Waiting for {name} to open Kindesk", p.name);
            sub = Lang.t("A notification on their phone asks them to open it.");
        } else {
            t = Lang.t("{name} said no", p.name);
            sub = Lang.t("You can ask again.");
        }
        remoteWaitTitle.setText(t);
        remoteWaitSub.setText(sub);
    }
    private TextView remoteStatus;
    private LinearLayout remoteKeys;
    private EditText remoteTyper;
    private String remoteTyped = "";
    private boolean remoteTyperBusy;
    private int remoteAskedFor = -1;
    private static final String SENTINEL = "\u200B";

    private void leaveRemoteMode() {
        if (!remoteMode) return;
        remoteMode = false;
        remoteWait = null;
        remoteStatus = null;
        remoteTyper = null;
        getWindow().getDecorView().setSystemUiVisibility(0);
    }

    /**
     * The other phone's screen fills this one. Touch it to tap, swipe or long-press there; a small bar gives Back,
     * Home, Apps, a live keyboard, talk and more. In a help session, control is asked for by itself.
     */
    private void showRemote(MeetingSession s, Room.Person p) {
        focusId = p.id;
        remoteMode = true;
        focusOverlay = null;
        focusCamera = null;
        focusControl = null;
        phoneKeys = null;
        root.removeAllViews();
        root.setBackgroundColor(0xFF000000);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(0xFF000000);
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap b = s.screens.get(p.id);
        if (b != null) img.setImageBitmap(b);
        focusImage = img;
        img.setOnTouchListener((v, e) -> {
            onFocusTouch(e);
            return true;
        });
        stage.addView(img, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        addPointerLayer(stage, img, p.id, true);
        if (b == null) {
            TextView loading = Ui.centered(this, Lang.t("Connecting to {name}'s screen…", p.name), 15, 0xFFC9C5E8, false);
            focusOverlay = loading;
            stage.addView(loading, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
        }

        // Top: who and what you can do, small, over the picture
        remoteStatus = Ui.text(this, "", 13, 0xFFFFFFFF, true);
        GradientDrawable tb = new GradientDrawable();
        tb.setColor(0xAA14112E);
        tb.setCornerRadius(Ui.dp(this, 99));
        remoteStatus.setBackground(tb);
        remoteStatus.setPadding(Ui.dp(this, 14), Ui.dp(this, 7), Ui.dp(this, 14), Ui.dp(this, 7));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        sl.topMargin = Ui.dp(this, 10);
        stage.addView(remoteStatus, sl);

        // Middle: waiting for Allow
        LinearLayout wait = new LinearLayout(this);
        wait.setOrientation(LinearLayout.VERTICAL);
        wait.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable wb = new GradientDrawable();
        wb.setColor(0xEE14112E);
        wb.setCornerRadius(Ui.dp(this, 22));
        wait.setBackground(wb);
        wait.setPadding(Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18));
        remoteWaitTitle = Ui.centered(this, Lang.t("Waiting for {name} to tap Allow…", p.name), 16, 0xFFFFFFFF, true);
        wait.addView(remoteWaitTitle);
        remoteWaitSub = Ui.centered(this, Lang.t("You can see the screen now. Taps work after they allow."), 13, 0xFFC9C5E8,
                false);
        wait.addView(remoteWaitSub, Ui.wide(this, 4));
        Button again = Ui.button(this, Lang.t("Ask to control"), true);
        again.setOnClickListener(v -> {
            s.requestControl(p.id);
            Toast.makeText(this, Lang.t("Asked {name}. Waiting for Allow…", p.name), Toast.LENGTH_SHORT).show();
        });
        wait.addView(again, Ui.wide(this, 12));
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(Ui.dp(this, 300),
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        remoteWait = wait;
        stage.addView(wait, wl);
        root.addView(stage, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Live keyboard row (hidden until the keyboard button)
        remoteKeys = new LinearLayout(this);
        remoteKeys.setBackgroundColor(0xFF221D45);
        remoteKeys.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        remoteKeys.setGravity(Gravity.CENTER_VERTICAL);
        remoteTyper = new EditText(this);
        remoteTyper.setTextColor(0xFFFFFFFF);
        remoteTyper.setHintTextColor(0xFF9C98B5);
        remoteTyper.setHint(Lang.t("Type here: it appears on their phone"));
        remoteTyper.setSingleLine(true);
        remoteTyper.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        remoteTyper.setText(SENTINEL);
        remoteTyper.setSelection(SENTINEL.length());
        remoteTyped = "";
        remoteTyper.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence c, int a, int b, int d) {
            }

            @Override
            public void onTextChanged(CharSequence c, int a, int b, int d) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                if (remoteTyperBusy) return;
                MeetingSession m = MeetingSession.current;
                if (m == null || focusId < 0) return;
                String now = e.toString();
                if (!now.startsWith(SENTINEL)) { // backspace with nothing left in the box: delete on their phone
                    m.deleteChar(focusId);
                    resetTyper(now.replace(SENTINEL, ""));
                    return;
                }
                String body = now.substring(SENTINEL.length());
                int same = 0;
                while (same < body.length() && same < remoteTyped.length() && body.charAt(same) == remoteTyped.charAt(same)) {
                    same++;
                }
                for (int i = same; i < remoteTyped.length(); i++) m.deleteChar(focusId);
                if (same < body.length()) m.typeText(focusId, body.substring(same), false);
                remoteTyped = body;
                if (body.length() > 120) resetTyper(""); // keep the box short; their phone keeps the text
            }
        });
        remoteTyper.setOnEditorActionListener((v, action, ev) -> {
            MeetingSession m = MeetingSession.current;
            if (m != null && focusId >= 0) m.typeText(focusId, "", true);
            resetTyper("");
            return true;
        });
        remoteKeys.addView(remoteTyper, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button enter = Ui.button(this, "\u21B5", true);
        enter.setOnClickListener(v -> {
            MeetingSession m = MeetingSession.current;
            if (m != null && focusId >= 0) m.typeText(focusId, "", true);
            resetTyper("");
        });
        remoteKeys.addView(enter, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 46)));
        remoteKeys.setVisibility(View.GONE);
        root.addView(remoteKeys);

        // Bottom bar: Back, Home, Apps, Keyboard, Talk, More
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(0xFF14112E);
        bar.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 8));
        String[] labels = {Lang.t("Back"), Lang.t("Home"), Lang.t("Apps"), Lang.t("Keyboard"),
                Lang.t(s.micOn ? "Mute" : "Talk"), Lang.t("More")};
        String[] glyphs = {"\u25C1", "\u25CB", "\u25A2", "\u2328", s.micOn ? "\u25CF" : "\u25CB", "\u22EF"};
        for (int i = 0; i < labels.length; i++) {
            final int which = i;
            LinearLayout k = new LinearLayout(this);
            k.setOrientation(LinearLayout.VERTICAL);
            k.setGravity(Gravity.CENTER);
            k.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 2));
            if (i == 4) {
                k.addView(new Icon(this, s.micOn ? Icon.MIC : Icon.MIC_OFF, s.micOn ? 0xFF13C2B3 : 0xFFFF8A8E),
                        new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
            } else {
                k.addView(Ui.centered(this, glyphs[i], 20, 0xFFFFFFFF, true));
            }
            k.addView(Ui.centered(this, labels[i], 11, 0xFFC9C5E8, false));
            k.setClickable(true);
            k.setOnClickListener(v -> remoteKey(which));
            bar.addView(k, new LinearLayout.LayoutParams(0, Ui.dp(this, 58), 1f));
        }
        root.addView(bar);
        shownPeopleKey = peopleKey(s);

        // In a help session, ask for control by itself the first time (the owner still taps Allow).
        if (!s.controlling.contains(p.id) && !s.askedControl.contains(p.id) && remoteAskedFor != p.id
                && "Viewing a phone".equals(s.mode)) {
            remoteAskedFor = p.id;
            s.requestControl(p.id);
        }
        updateRemote(s);
    }

    private void resetTyper(String keep) {
        if (remoteTyper == null) return;
        remoteTyperBusy = true;
        remoteTyper.setText(SENTINEL + keep);
        remoteTyper.setSelection(remoteTyper.getText().length());
        remoteTyped = keep;
        remoteTyperBusy = false;
    }

    private void remoteKey(int which) {
        MeetingSession s = MeetingSession.current;
        if (s == null || focusId < 0) return;
        switch (which) {
            case 0:
                s.phoneButton(focusId, Room.GLOBAL_BACK);
                break;
            case 1:
                s.phoneButton(focusId, Room.GLOBAL_HOME);
                break;
            case 2:
                s.phoneButton(focusId, Room.GLOBAL_RECENTS);
                break;
            case 3: {
                if (remoteKeys == null || remoteTyper == null) return;
                boolean show = remoteKeys.getVisibility() != View.VISIBLE;
                remoteKeys.setVisibility(show ? View.VISIBLE : View.GONE);
                android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager)
                        getSystemService(INPUT_METHOD_SERVICE);
                if (show) {
                    resetTyper("");
                    remoteTyper.requestFocus();
                    if (im != null) im.showSoftInput(remoteTyper, 0);
                    Toast.makeText(this, Lang.t("First tap the box on their screen, then type here."),
                            Toast.LENGTH_SHORT).show();
                } else if (im != null) {
                    im.hideSoftInputFromWindow(remoteTyper.getWindowToken(), 0);
                }
                break;
            }
            case 4:
                toggleMic();
                showRemoteAgain();
                break;
            default:
                remoteMore(s);
                break;
        }
    }

    private void showRemoteAgain() {
        MeetingSession s = MeetingSession.current;
        if (s == null || focusId < 0) return;
        Room.Person p = s.person(focusId);
        if (p != null) showRemote(s, p);
    }

    private void remoteMore(MeetingSession s) {
        boolean in = s.controlling.contains(focusId);
        boolean doc = Tools.on(this, Tools.DOCTOR) && in;
        String[] items = {
                Lang.t("Notifications"),
                Lang.t(in ? "Stop control" : "Ask to control"),
                Lang.t("Chat") + (s.unreadChat > 0 ? " (" + s.unreadChat + ")" : ""),
                Lang.t("All screens"),
                Lang.t(s.isHost ? "End session" : "Leave"),
                Lang.t("Sound") + ": " + Lang.t(AudioRoute.name(AudioRoute.current())),
                Lang.t("Read & explain this screen (AI)"),
                Lang.t("Send a file"),
                Lang.t(s.teachingOn.contains(focusId) ? "Teach mode: stop and save guide" : "Teach mode: save my steps "
                        + "as a guide"),
                doc ? Lang.t("Phone Doctor") : null};
        if (!doc) items = java.util.Arrays.copyOf(items, 9);
        if (!in) items[8] = null;
        java.util.List<String> shown = new java.util.ArrayList<>();
        java.util.List<Integer> map = new java.util.ArrayList<>();
        for (int i = 0; i < items.length; i++) {
            if (items[i] == null) continue;
            if (i == 6 && !Tools.usable(this, "docreader")) continue;
            if (i == 8 && !Tools.on(this, "guides")) continue;
            shown.add(items[i]);
            map.add(i);
        }
        new AlertDialog.Builder(this).setItems(shown.toArray(new String[0]), (d, which) -> {
            int w = map.get(which);
            if (w == 5) {
                chooseAudio();
                return;
            }
            if (w == 6) {
                Bitmap shot = s.screens.get(focusId);
                if (shot == null) Toast.makeText(this, Lang.t("No picture of the screen yet."), Toast.LENGTH_SHORT).show();
                else DocReader.explain(this, s.server(), shot);
                return;
            }
            if (w == 7) {
                MeetingTools.pickFile(this);
                return;
            }
            if (w == 8) {
                MeetingTools.toggleTeach(this, s, focusId);
                return;
            }
            if (w == 9) {
                s.askDoctor(focusId);
                Toast.makeText(this, Lang.t("Checking the phone…"), Toast.LENGTH_SHORT).show();
                return;
            }
            switch (w) {
                case 0:
                    s.phoneButton(focusId, Room.GLOBAL_NOTIFICATIONS);
                    break;
                case 1:
                    if (in) s.stopControl(focusId);
                    else s.requestControl(focusId);
                    updateRemote(s);
                    break;
                case 2:
                    openPanel(MeetingExtras.CHAT);
                    break;
                case 3:
                    focusId = -1;
                    showMeeting();
                    break;
                default:
                    s.ui = null;
                    s.leave();
                    focusId = -1;
                    panel = null;
                    leaveRemoteMode();
                    finish();
                    break;
            }
        }).show();
    }

    // ------------------------------------------------------------------ Guide maker

    /** Saves the guide's pictures to the phone's Pictures folder and shares them with the steps as text. */
    private void finishGuide(MeetingSession s) {
        s.guideRecording = false;
        java.util.List<Bitmap> shots = new java.util.ArrayList<>(s.guideShots);
        if (shots.isEmpty()) {
            Toast.makeText(this, Lang.t("No steps yet. Open your app and do the steps while sharing."), Toast.LENGTH_LONG)
                    .show();
            showMeeting();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this, Lang.t("Saving guides needs Android 10 or newer."), Toast.LENGTH_LONG).show();
            return;
        }
        EditText title = Ui.input(this, Lang.t("Guide name, e.g. How to apply leave"), InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("{name} steps ready", String.valueOf(shots.size())))
                .setView(title)
                .setNegativeButton(Lang.t("Cancel"), (d, w) -> showMeeting())
                .setPositiveButton(Lang.t("Save and share"), (d, w) -> {
                    String name = title.getText().toString().trim();
                    if (name.isEmpty()) name = "Kindesk guide";
                    saveGuide(name, shots);
                    s.guideShots.clear();
                    showMeeting();
                })
                .show();
    }

    void saveGuide(String name, java.util.List<Bitmap> shots) {
        Usage.count(this, "guide_saved");
        java.util.ArrayList<android.net.Uri> uris = new java.util.ArrayList<>();
        String safe = name.replaceAll("[^A-Za-z0-9 _-]", "").trim();
        if (safe.isEmpty()) safe = "Kindesk guide";
        StringBuilder text = new StringBuilder(name).append('\n');
        for (int i = 0; i < shots.size(); i++) {
            try {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, safe + " - step " + (i + 1) + ".jpg");
                cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Kindesk Guides/" + safe);
                android.net.Uri u = getContentResolver().insert(
                        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (u == null) continue;
                try (java.io.OutputStream os = getContentResolver().openOutputStream(u)) {
                    if (os != null) shots.get(i).compress(Bitmap.CompressFormat.JPEG, 88, os);
                }
                uris.add(u);
                text.append(Lang.t("Step")).append(' ').append(i + 1).append('\n');
            } catch (Exception ignored) {
                // Skip a picture that could not be saved.
            }
        }
        if (uris.isEmpty()) {
            Toast.makeText(this, Lang.t("Could not save the guide."), Toast.LENGTH_LONG).show();
            return;
        }
        text.append("\nMade with Kindesk Guide maker · kindesk.onrender.com/get");
        Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE);
        send.setType("image/jpeg");
        send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        send.putExtra(Intent.EXTRA_TEXT, text.toString());
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Toast.makeText(this, Lang.t("Saved in Pictures › Kindesk Guides."), Toast.LENGTH_LONG).show();
        startActivity(Intent.createChooser(send, Lang.t("Share guide")));
    }

    // ------------------------------------------------------------------ Phone Doctor

    // ------------------------------------------------------------------ drawing, files, quiz, teach (MeetingSession.Ui)

    private PointerView pointerView;

    @Override
    public void marksChanged() {
        runOnUiThread(() -> {
            if (pointerView != null) pointerView.invalidate();
        });
    }

    @Override
    public void fileArrived(MeetingSession.Incoming f) {
        runOnUiThread(() -> MeetingTools.fileArrived(this, f));
    }

    @Override
    public void quizChanged() {
        runOnUiThread(() -> {
            MeetingSession s = MeetingSession.current;
            if (s != null) MeetingTools.showQuiz(this, s);
        });
    }

    @Override
    public void teachReady(String helper) {
        runOnUiThread(() -> {
            MeetingSession s = MeetingSession.current;
            if (s != null) MeetingTools.teachReady(this, s, helper);
        });
    }

    /** Lays a drawing layer over a screen picture, with a small Draw button in the corner. */
    private void addPointerLayer(FrameLayout stage, ImageView img, int owner, boolean phone) {
        PointerView pv = new PointerView(this, img, owner, phone ? 1800 : 5000);
        pointerView = pv;
        stage.addView(pv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        if (!Tools.on(this, "pointer")) return;
        TextView pen = Ui.text(this, "\u270F " + Lang.t("Draw"), 13, 0xFFFFFFFF, true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xCC14112E);
        g.setCornerRadius(Ui.dp(this, 99));
        pen.setBackground(g);
        pen.setPadding(Ui.dp(this, 12), Ui.dp(this, 7), Ui.dp(this, 12), Ui.dp(this, 7));
        pen.setOnClickListener(v -> {
            pv.drawing = !pv.drawing;
            pen.setText(pv.drawing ? "\u2713 " + Lang.t("Drawing: tap to stop") : "\u270F " + Lang.t("Draw"));
            g.setColor(pv.drawing ? 0xEEE5484D : 0xCC14112E);
            if (pv.drawing) {
                Toast.makeText(this, Lang.t("Draw a circle or tap once to show \"tap here\". Everyone sees it."),
                        Toast.LENGTH_SHORT).show();
            }
        });
        pen.setOnLongClickListener(v -> {
            MeetingSession s = MeetingSession.current;
            if (s != null) s.sendMark(owner, Room.PT_CLEAR, 0, null);
            return true;
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        lp.rightMargin = Ui.dp(this, 10);
        lp.bottomMargin = Ui.dp(this, 10);
        stage.addView(pen, lp);
    }

    @Override
    public void doctorReady(int fromId) {
        runOnUiThread(() -> {
            MeetingSession s = MeetingSession.current;
            if (s == null) return;
            String r = s.doctor.get(fromId);
            if (r == null) return;
            showDoctor(s, fromId, r);
        });
    }

    /** One look at the other phone's health, each problem with a one-tap fix. */
    private void showDoctor(MeetingSession s, int id, String report) {
        Usage.count(this, "phone_doctor");
        java.util.Map<String, String> v = new java.util.HashMap<>();
        for (String kv : report.split(";")) {
            int eq = kv.indexOf('=');
            if (eq > 0) v.put(kv.substring(0, eq), kv.substring(eq + 1));
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), 0);
        final AlertDialog[] dlg = new AlertDialog[1];
        int b = num(v.get("b"), -1);
        boolean charging = "1".equals(v.get("c"));
        doctorRow(box, Lang.t("Battery"), b < 0 ? "?" : b + "%" + (charging ? " · " + Lang.t("charging") : ""),
                b >= 0 && b < 20 && !charging, Lang.t("Battery saver"), () -> fix(s, id, "settings:battery", dlg));
        long free = num(v.get("sf"), -1);
        long total = num(v.get("st"), -1);
        boolean full = free >= 0 && total > 0 && free * 100 / total < 10;
        doctorRow(box, Lang.t("Storage"), free < 0 ? "?" : Lang.t("{name} free", gb(free)) + (total > 0 ? " / " + gb(total) : ""),
                full, Lang.t("Free up space"), () -> fix(s, id, "settings:storage", dlg));
        String net = v.containsKey("net") ? v.get("net") : "?";
        boolean noNet = "none".equals(net);
        doctorRow(box, Lang.t("Internet"), "wifi".equals(net) ? "Wi-Fi" : "mobile".equals(net) ? Lang.t("Mobile data")
                : noNet ? Lang.t("Not connected") : net, noNet, Lang.t("Turn on"), () -> fix(s, id, "settings:data", dlg));
        boolean air = "1".equals(v.get("air"));
        doctorRow(box, Lang.t("Airplane mode"), air ? Lang.t("On") : Lang.t("Off"), air, Lang.t("Turn off"),
                () -> fix(s, id, "settings:airplane", dlg));
        String ring = v.containsKey("ring") ? v.get("ring") : "?";
        int vol = num(v.get("vol"), -1);
        boolean quiet = !"normal".equals(ring) || (vol >= 0 && vol < 20);
        doctorRow(box, Lang.t("Sound"), ("silent".equals(ring) ? Lang.t("Silent") : "vibrate".equals(ring) ? Lang.t("Vibrate")
                : Lang.t("Normal")) + (vol >= 0 ? " · " + vol + "%" : ""), quiet, Lang.t("Sound up"),
                () -> fix(s, id, "volup", dlg));
        Room.Person p = s.person(id);
        dlg[0] = new AlertDialog.Builder(this)
                .setTitle(Lang.t("Phone Doctor") + (p == null ? "" : " · " + p.name))
                .setView(box)
                .setNeutralButton(Lang.t("Check again"), (d, w) -> s.askDoctor(id))
                .setPositiveButton(Lang.t("Close"), null)
                .show();
    }

    private void fix(MeetingSession s, int id, String op, AlertDialog[] dlg) {
        s.doctorFix(id, op);
        if (dlg[0] != null) dlg[0].dismiss();
        Toast.makeText(this, Lang.t("Done on their phone. Finish it on their screen if needed."), Toast.LENGTH_LONG).show();
    }

    private void doctorRow(LinearLayout box, String name, String value, boolean problem, String fixLabel, Runnable fix) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        TextView dot = Ui.text(this, problem ? "\u25CF" : "\u2713", 15, problem ? 0xFFD92D20 : 0xFF7E3BED, true);
        r.addView(dot, new LinearLayout.LayoutParams(Ui.dp(this, 24), LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(Ui.text(this, name, 14, Ui.INK, true));
        t.addView(Ui.text(this, value, 13, problem ? 0xFFB42318 : Ui.MUTED, false));
        r.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (problem) {
            Button f = Ui.button(this, fixLabel, true);
            f.setTextSize(13);
            f.setOnClickListener(x -> fix.run());
            r.addView(f);
        }
        box.addView(r);
    }

    private static int num(String s, int d) {
        try {
            return s == null ? d : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return d;
        }
    }

    private static String gb(long mb) {
        return mb >= 1000 ? String.format(java.util.Locale.ROOT, "%.1f GB", mb / 1000.0) : mb + " MB";
    }

    /** Keeps the remote view's top line and the Allow card in step with what the owner allowed. */
    private void updateRemote(MeetingSession s) {
        if (!remoteMode || remoteStatus == null || focusId < 0) return;
        Room.Person p = s.person(focusId);
        if (p == null) return;
        boolean in = s.controlling.contains(p.id);
        Byte level = s.accessTo.get(p.id);
        String what = !in ? Lang.t("Watching") : Lang.t(MeetingSession.accessName(level == null ? Room.ACCESS_FULL : level));
        if (in && s.mirrorAll && s.controlling.size() > 1) {
            what = (s.smartMirror ? Lang.t("Smart") : Lang.t("Exact spot")) + " · " + Lang.t("Same tap on all phones");
        }
        remoteStatus.setText((in ? "\u25CF " : "") + p.name + " · " + what);
        Byte cs = s.controlState.get(p.id);
        boolean blocked = in && cs != null && (cs == Room.CS_STOPPED || cs == Room.CS_PRIVATE || cs == Room.CS_SECURE);
        if (remoteWait != null) remoteWait.setVisibility(in && !blocked ? View.GONE : View.VISIBLE);
        if (!in || blocked) waitText(s, p);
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
        float[] n = toScreenRaw(e.getRawX(), e.getRawY());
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

    /** Like {@link #toScreen} but from a point on this phone's screen, wherever the picture sits. */
    private float[] toScreenRaw(float rawX, float rawY) {
        ImageView img = focusImage;
        if (img == null) return null;
        int[] at = new int[2];
        img.getLocationOnScreen(at);
        return toScreen(rawX - at[0], rawY - at[1]);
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
        countView.setText(n == 0 ? "· " + Lang.t("Connecting…") : "· " + n + " " + Lang.t(n == 1 ? "person" : "people"));
    }

    private static String moreLabel(MeetingSession s) {
        int n = s.unreadChat + (s.amMod() ? s.waitList.size() : 0);
        return n > 0 ? "More (" + n + ")" : "More";
    }

    private static String peopleKey(MeetingSession s) {
        StringBuilder sb = new StringBuilder();
        sb.append(s.sharing).append(s.micOn).append(s.controlledBy).append(s.unreadChat > 0);
        sb.append(s.waiting).append(s.roomFlags).append(s.waitList.size()).append(s.speaking).append(s.myRoom).append('|');
        sb.append(s.mirrorAll).append(s.myAccess).append(s.fleetGap > 0).append(s.askedControl).append(s.accessTo).append('|');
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
        // The whole screen, never "one app" (Android 14+): with one app the picture freezes when they switch apps.
        startActivityForResult(Build.VERSION.SDK_INT >= 34
                ? mpm.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
                : mpm.createScreenCaptureIntent(), REQUEST_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MeetingTools.REQUEST_FILE) {
            if (resultCode == RESULT_OK && data != null) MeetingTools.onFilePicked(this, data.getData());
            return;
        }
        if (requestCode == REQUEST_TRUST_ONCE) {
            MeetingSession s = MeetingSession.current;
            if (s != null && trustFrom >= 0) {
                if (resultCode == RESULT_OK) {
                    s.fleetTrusted = true; // this session only: ends when the meeting ends
                    allowWindow(trustFrom, trustName, trustShareFirst);
                } else {
                    s.refuseControl(trustFrom);
                }
            }
            trustFrom = -1;
            return;
        }
        if (requestCode == REQUEST_FLEET_TRUST) {
            MeetingSession s = MeetingSession.current;
            if (s != null && resultCode == RESULT_OK) {
                s.fleetTrusted = true;
                Toast.makeText(this, Lang.t("This Fleet can now ask to control this phone. Only until you leave."),
                        Toast.LENGTH_LONG).show();
            }
            showMeeting();
            return;
        }
        if (requestCode != REQUEST_CAPTURE) return;
        if (resultCode != RESULT_OK || data == null) {
            Toast.makeText(this, "Screen sharing was not started.", Toast.LENGTH_SHORT).show();
            MeetingSession s = MeetingSession.current;
            if (s != null && s.allowAfterShare >= 0) {
                int who = s.allowAfterShare;
                s.allowAfterShare = -1;
                s.controlStatus(who, Room.CS_NO_SHARE); // tell the helper instead of leaving them waiting
                s.declineQuietly(who);
            }
            backToTheirApp();
            return;
        }
        startForegroundService(new Intent(this, MeetingService.class)
                .setAction(MeetingService.ACTION_START_SHARE)
                .putExtra(MeetingService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(MeetingService.EXTRA_PERMISSION, data));
        if (returnAfterAnswer) root.postDelayed(this::backToTheirApp, 1200); // sharing has started: back to their app
    }

    private void refreshButtons(MeetingSession s) {
        fillBar(s);
    }

    private void confirmLeave() {
        MeetingSession s = MeetingSession.current;
        if (s == null) return;
        new AlertDialog.Builder(this)
                .setTitle(s.isHost ? "End the meeting?" : "Leave the meeting?")
                .setMessage(s.isHost ? "Everyone will be disconnected." : "You can join again with the same code.")
                .setPositiveButton(s.isHost ? "End" : "Leave", (d, w) -> {
                    String pack = Tools.on(this, Tools.PACK) && s.hasPackContent() ? s.meetingPack() : null;
                    s.ui = null;
                    s.leave();
                    focusId = -1;
                    showSetup();
                    if (pack != null) {
                        new AlertDialog.Builder(this)
                                .setTitle(Lang.t("Send the meeting pack?"))
                                .setMessage(Lang.t("People, time, tasks and notes in one message, ready for WhatsApp."))
                                .setPositiveButton(Lang.t("Share"), (d2, w2) -> MeetingExtras.sharePack(this, pack))
                                .setNegativeButton(Lang.t("Not now"), null)
                                .show();
                    }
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
            if (pipView != null) {
                updatePip(s);
                return;
            }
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
            if (focusId < 0 && isFleetControl(s) && !fleetKey(s).equals(shownFleetKey)) showMeeting();
            maybeAutoFocus(s);
            refreshButtons(s);
            updateCount(s);
            updateFocusBar(s);
            updateRemote(s);
        });
    }

    @Override
    public void onScreen(int personId) {
        runOnUiThread(() -> {
            MeetingSession s = MeetingSession.current;
            if (s == null) return;
            if (pipView != null) {
                updatePip(s);
                return;
            }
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
            fillBar(s);
            renderAdmit(s);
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
        MeetingSession gone = MeetingSession.lastClosed;
        MeetingSession.lastClosed = null;
        runOnUiThread(() -> {
            focusId = -1;
            if (shouldReconnect(gone, reason)) {
                reconnectTries++;
                Toast.makeText(this, Lang.t("Connection dropped. Reconnecting…"), Toast.LENGTH_LONG).show();
                autoFocusShared = "Viewing a phone".equals(gone.mode);
                joinFrom(nameOrPhone(), gone.code);
                return;
            }
            reconnectTries = 0;
            Toast.makeText(this, reason, Toast.LENGTH_LONG).show();
            showSetup();
        });
    }

    private int reconnectTries;
    private long lastReconnectAt;

    /**
     * After a network drop (not a goodbye from the host, not leaving, not being removed), join the same code again
     * by itself, a few times. The host's phone reconnects too, so both meet again without anyone typing a code.
     */
    private boolean shouldReconnect(MeetingSession s, String reason) {
        if (System.currentTimeMillis() - lastReconnectAt > 120_000) reconnectTries = 0; // an old drop does not count
        if (s == null || s.isHost || !s.viaInternet || reconnectTries >= 3 || reason == null) return false;
        lastReconnectAt = System.currentTimeMillis();
        return reason.startsWith("The meeting ended or the connection was lost")
                || reason.startsWith("The host ended the meeting") // the server says this when the host's network drops
                || reason.startsWith("The internet server closed the connection")
                || reason.contains("timed out") || reason.contains("Connection reset");
    }
}
