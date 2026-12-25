package app.kindesk;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * The extra meeting screens on Android: More menu, chat, participants (with host and
 * co-host controls), reactions, polls and the shared whiteboard.
 */
final class MeetingExtras {

    private MeetingExtras() {
    }

    static final String CHAT = "chat";
    static final String PEOPLE = "people";
    static final String BOARD = "board";

    private static final int PANEL_BG = 0xFF1D1942;
    private static final int SOFT_TEXT = 0xFFC9C5E8;

    // ------------------------------------------------------------------ More menu

    // ------------------------------------------------------------------ AI mode

    private static String langLabel(String code) {
        return "mr".equals(code) ? "मराठी" : "hi".equals(code) ? "हिंदी" : "English";
    }

    private static String myLang() {
        String l = Lang.current();
        return l == null ? "en" : l;
    }

    /** Runs one AI action away from the screen with a small "working" box, then shows the answer. */
    private static void runAi(MeetingActivity a, String working, java.util.function.Supplier<String[]> job,
            java.util.function.Consumer<String> ok) {
        AlertDialog wait = new AlertDialog.Builder(a).setMessage(working).setCancelable(false).show();
        Thread t = new Thread(() -> {
            String[] r = job.get();
            a.runOnUiThread(() -> {
                wait.dismiss();
                if ("ok".equals(r[0])) ok.accept(r[1]);
                else new AlertDialog.Builder(a).setTitle(Lang.t("AI")).setMessage(r[1])
                        .setPositiveButton(Lang.t("OK"), null).show();
            });
        }, "kindesk-ai");
        t.setDaemon(true);
        t.start();
    }

    private static boolean needTranscript(MeetingActivity a, MeetingSession s) {
        if (s.transcript().trim().length() >= 40) return true;
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("Nothing to read yet"))
                .setMessage(Lang.t("AI works from what was said. Turn on More → Take meeting notes, and ask people to turn "
                        + "on More → Make captions of my speech. Then try again."))
                .setPositiveButton(Lang.t("OK"), null)
                .show();
        return false;
    }

    static void aiMinutes(MeetingActivity a, MeetingSession s) {
        Usage.count(a, "ai_minutes");
        if (!needTranscript(a, s)) return;
        runAi(a, Lang.t("AI is writing the minutes…"),
                () -> Plans.ai(a, s.server(), "minutes", s.transcript(), null, myLang(), null),
                text -> {
                    s.aiMinutes = text;
                    new AlertDialog.Builder(a)
                            .setTitle(Lang.t("AI minutes"))
                            .setMessage(text + "\n\n" + Lang.t("AI can make mistakes. Check names and numbers."))
                            .setNeutralButton(Lang.t("Close"), null)
                            .setPositiveButton(Lang.t("Share meeting pack"), (d, w) -> sharePack(a, s.meetingPack()))
                            .show();
                });
    }

    static void chooseCaptionLang(MeetingActivity a, MeetingSession s) {
        Usage.count(a, "translate");
        String[] codes = {"mr", "hi", "en", null};
        String[] names = {"मराठी", "हिंदी", "English", Lang.t("Off")};
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("Translate others' captions into"))
                .setItems(names, (d, w) -> {
                    s.captionLang = codes[w];
                    if (codes[w] != null) {
                        if (!s.showCaptions) s.showCaptions = true;
                        Toast.makeText(a, Lang.t("Captions will appear in {name}. People must turn on their captions.",
                                names[w]), Toast.LENGTH_LONG).show();
                    }
                    a.refresh();
                })
                .show();
    }

    static void askMeeting(MeetingActivity a, MeetingSession s) {
        Usage.count(a, "ai_ask");
        if (!needTranscript(a, s)) return;
        EditText q = Ui.input(a, Lang.t("e.g. What price did we agree?"), InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("Ask about this meeting"))
                .setView(q)
                .setNegativeButton(Lang.t("Cancel"), null)
                .setPositiveButton(Lang.t("Ask"), (d, w) -> {
                    String question = q.getText().toString().trim();
                    if (question.isEmpty()) return;
                    runAi(a, Lang.t("Looking through the meeting…"),
                            () -> Plans.ai(a, s.server(), "ask", s.transcript(), question, myLang(), null),
                            answer -> new AlertDialog.Builder(a).setTitle(question).setMessage(answer)
                                    .setPositiveButton(Lang.t("OK"), null).show());
                })
                .show();
    }

    /** Task tracker: who does what by when. Add during the meeting; share the list any time. */
    static void showTasks(MeetingActivity a, MeetingSession s) {
        Usage.count(a, "tasks");
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(a, 20);
        box.setPadding(p, Ui.dp(a, 4), p, 0);
        String list = s.tasksText();
        TextView now = Ui.text(a, list.isEmpty() ? Lang.t("No tasks yet. Add the first one below.") : list, 14,
                Ui.INK, false);
        box.addView(now);
        EditText what = Ui.input(a, Lang.t("What needs to be done"), InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText who = Ui.input(a, Lang.t("Who (name)"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText when = Ui.input(a, Lang.t("By when (e.g. Friday)"), InputType.TYPE_CLASS_TEXT);
        box.addView(what, Ui.wide(a, 12));
        box.addView(who, Ui.wide(a, 8));
        box.addView(when, Ui.wide(a, 8));
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("Task tracker"))
                .setView(box)
                .setNeutralButton(Lang.t("Share list"), (d, w) -> {
                    if (s.tasks.isEmpty()) {
                        Toast.makeText(a, Lang.t("No tasks yet."), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    sharePack(a, "Tasks from our Kindesk meeting\n\n" + s.tasksText());
                })
                .setNegativeButton(Lang.t("Close"), null)
                .setPositiveButton(Lang.t("Add task"), (d, w) -> {
                    s.addTask(who.getText().toString(), what.getText().toString(), when.getText().toString());
                    showTasks(a, s);
                })
                .show();
    }

    /** Sends text through WhatsApp or any app the person picks. */
    static void sharePack(Context a, String text) {
        Usage.count(a, "meeting_pack");
        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(android.content.Intent.EXTRA_TEXT, text);
        android.content.Intent chooser = android.content.Intent.createChooser(send, Lang.t("Share meeting pack"));
        if (!(a instanceof android.app.Activity)) chooser.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        a.startActivity(chooser);
    }

    static void showMore(MeetingActivity a, MeetingSession s) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        // Quick basics first: hand, camera flip, data saver
        labels.add(Lang.t(s.handUp ? "Lower my hand" : "Raise my hand"));
        actions.add(() -> {
            s.setHand(!s.handUp);
            Toast.makeText(a, Lang.t(s.handUp ? "Hand raised" : "Hand lowered"), Toast.LENGTH_SHORT).show();
            a.refresh();
        });
        if (s.cameraOn) {
            labels.add(Lang.t(CameraCapture.useBack ? "Flip to front camera" : "Flip to back camera"));
            actions.add(() -> a.startService(new android.content.Intent(a, MeetingService.class)
                    .setAction(MeetingService.ACTION_CAMERA_FLIP)));
        }
        labels.add(Lang.t("Send a file") + (s.sendingFile != null ? " (" + s.sendingPercent + "%)" : ""));
        actions.add(() -> MeetingTools.pickFile(a));
        if (s.amMod() && Tools.usable(a, "classquiz")) {
            MeetingSession.Quiz qz = s.quiz;
            boolean running = qz != null && qz.myCorrectOption >= 0 && qz.correct < 0;
            labels.add(Lang.t(running ? "Class quiz: show answers" : "Class quiz"));
            actions.add(() -> {
                if (running) MeetingTools.showQuiz(a, s);
                else MeetingTools.quizSetup(a, s);
            });
        }
        labels.add(Lang.t("Data saver") + ": " + Lang.t(s.dataSaver ? "On" : "Off"));
        actions.add(() -> {
            s.dataSaver = !s.dataSaver;
            Toast.makeText(a, Lang.t(s.dataSaver ? "Data saver on: smaller pictures, less mobile data."
                    : "Data saver off: full-quality pictures."), Toast.LENGTH_LONG).show();
            a.refresh();
        });
        // AI mode (Kindesk Secretary)
        if (!"Kindesk Fleet".equals(s.mode)) {
            if (Tools.usable(a, Tools.AI_MINUTES)) {
                labels.add(Lang.t("AI minutes") + (s.aiMinutes != null ? " \u2713" : ""));
                actions.add(() -> aiMinutes(a, s));
            }
            if (Tools.usable(a, Tools.TRANSLATE)) {
                labels.add(Lang.t("Translate captions") + (s.captionLang != null ? ": " + langLabel(s.captionLang) : ""));
                actions.add(() -> chooseCaptionLang(a, s));
            }
            if (Tools.usable(a, Tools.ASK)) {
                labels.add(Lang.t("Ask about this meeting"));
                actions.add(() -> askMeeting(a, s));
            }
            if (!Plans.premium(a) && Tools.on(a, Tools.AI_MINUTES)) {
                labels.add(Lang.t("AI tools (Premium)"));
                actions.add(() -> Toast.makeText(a, Lang.t("AI minutes, translation and questions are Premium. See "
                        + "Profile → Kindesk Plans."), Toast.LENGTH_LONG).show());
            }
        }
        // Kindesk Tools switched on for meetings
        if (Tools.on(a, Tools.TASKS) && !"Kindesk Fleet".equals(s.mode)) {
            labels.add(Lang.t("Task tracker") + (s.tasks.isEmpty() ? "" : " (" + s.tasks.size() + ")"));
            actions.add(() -> showTasks(a, s));
        }
        if (Tools.on(a, Tools.PACK) && s.hasPackContent()) {
            labels.add(Lang.t("Share meeting pack"));
            actions.add(() -> sharePack(a, s.meetingPack()));
        }
        if (s.amMod() || "Kindesk Fleet".equals(s.mode)) {
            int phones = 0;
            for (Room.Person p : s.people) if (p.id != s.myId && p.isPhone()) phones++;
            int asked = phones - s.controlling.size();
            if (asked > 0) {
                labels.add("Control all phones (" + asked + ")");
                actions.add(() -> {
                    int n = s.requestControlAll();
                    Toast.makeText(a, "Asked " + n + " phones. Each owner taps \"Share and allow\" on their phone.",
                            Toast.LENGTH_LONG).show();
                });
            }
        }
        if (s.controlling.size() >= 2) {
            labels.add(s.mirrorAll ? "Same tap on all phones: ON (tap to turn off)"
                    : "Same tap on all " + s.controlling.size() + " phones");
            actions.add(() -> {
                s.mirrorAll = !s.mirrorAll;
                Toast.makeText(a, s.mirrorAll ? "Every tap, swipe and text now goes to all " + s.controlling.size()
                        + " phones." : "Taps go only to the phone you are looking at.", Toast.LENGTH_LONG).show();
                a.refresh();
            });
        }
        labels.add("Chat" + (s.unreadChat > 0 ? " (" + s.unreadChat + " new)" : ""));
        actions.add(() -> a.openPanel(CHAT));
        labels.add("Participants (" + s.people.size() + ")" + (s.amMod() && !s.waitList.isEmpty()
                ? " · " + s.waitList.size() + " waiting" : ""));
        actions.add(() -> a.openPanel(PEOPLE));
        labels.add("Send a reaction");
        actions.add(() -> showReactions(a, s));
        labels.add("Whiteboard");
        actions.add(() -> a.openPanel(BOARD));
        Room.Poll poll = s.poll;
        if (poll != null) {
            labels.add(poll.open ? "Poll: vote / see results" : "Poll results");
            actions.add(() -> showPoll(a, s, poll));
        }
        if (s.amMod()) {
            labels.add("Start a poll");
            actions.add(() -> startPoll(a, s));
        }
        labels.add(s.showCaptions ? "Hide captions" : "Show captions");
        actions.add(() -> {
            s.showCaptions = !s.showCaptions;
            a.captionsChanged();
        });
        labels.add(s.myCaptionsOn() ? "Stop making captions of my speech" : "Make captions of my speech");
        actions.add(() -> {
            if (s.myCaptionsOn()) {
                s.setMyCaptions(false);
                Toast.makeText(a, "Your speech is no longer captioned.", Toast.LENGTH_SHORT).show();
            } else if (!CaptionEngine.supported(a)) {
                Toast.makeText(a, "Captions need Android 13 or newer with on-device speech recognition.",
                        Toast.LENGTH_LONG).show();
            } else {
                s.setMyCaptions(true);
                Toast.makeText(a, s.micOn ? "Captions on. Speech is turned into text on this phone."
                        : "Captions on. Turn your mic on to start.", Toast.LENGTH_LONG).show();
            }
        });
        if (s.amMod()) {
            labels.add(s.roomCount() > 0 ? "Breakout rooms (open)" : "Breakout rooms");
            actions.add(() -> showBreakout(a, s));
            labels.add(s.myNotesOn() ? "Stop meeting notes" : "Take meeting notes (on this phone)");
            actions.add(() -> {
                if (s.myNotesOn()) {
                    s.setMyNotes(false);
                    Toast.makeText(a, "Notes stopped. They are saved in History when the meeting ends.",
                            Toast.LENGTH_LONG).show();
                } else {
                    new AlertDialog.Builder(a)
                            .setTitle("Take meeting notes?")
                            .setMessage("This phone will note what people say (from live captions) and the public chat, "
                                    + "and make a short summary: topics, decisions, action items and questions. "
                                    + "Everything stays on this phone and goes into History. Everyone in the meeting "
                                    + "sees NOTES. Private messages are never noted.\n\nFor speech to be noted, people "
                                    + "turn on \"Make captions of my speech\".")
                            .setPositiveButton("Start notes", (d, w) -> s.setMyNotes(true))
                            .setNegativeButton("Cancel", null)
                            .show();
                }
            });
            if (s.myNotesOn()) {
                labels.add("Share notes so far");
                actions.add(() -> {
                    String n = s.notesSoFar();
                    if (n == null) {
                        Toast.makeText(a, "Nothing noted yet.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(android.content.Intent.EXTRA_TEXT, n);
                    a.startActivity(android.content.Intent.createChooser(send, "Send the meeting notes"));
                });
            }
            labels.add("Record this meeting");
            actions.add(() -> new AlertDialog.Builder(a)
                    .setTitle("Recording")
                    .setMessage("Recording is done in the Kindesk Windows app: press Record there and the meeting "
                            + "is saved as a video on that computer. Everyone sees when a meeting is being recorded."
                            + "\n\nOn this phone you can also use Android's own screen recorder.")
                    .setPositiveButton("OK", null)
                    .show());
        }
        if (s.amHost()) {
            labels.add(s.webinar() ? "End webinar mode" : "Webinar mode (big audience)");
            actions.add(() -> {
                if (s.webinar()) {
                    s.setWebinar(false);
                    return;
                }
                new AlertDialog.Builder(a)
                        .setTitle("Turn on webinar mode?")
                        .setMessage("For big audiences (up to 1,000 people). Only you and panelists (co-hosts) talk, "
                                + "share and show cameras. Everyone else watches, raises hands and sends questions that "
                                + "only you and the panelists see. Make someone a panelist from Participants.")
                        .setPositiveButton("Turn on", (d, w) -> s.setWebinar(true))
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }
        labels.add(a.speakerView ? "Switch to gallery view" : "Switch to speaker view");
        actions.add(a::toggleView);
        if (s.isHost) {
            labels.add("Share meeting link");
            actions.add(a::shareInviteNow);
        }
        new AlertDialog.Builder(a)
                .setTitle("More")
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("Close", null)
                .show();
    }

    static void showReactions(MeetingActivity a, MeetingSession s) {
        String[] items = new String[Room.REACTIONS.length];
        for (int i = 0; i < items.length; i++) items[i] = Room.REACTIONS[i] + "  " + Room.REACTION_NAMES[i];
        new AlertDialog.Builder(a)
                .setTitle("Send a reaction")
                .setItems(items, (d, which) -> s.react(which))
                .setNegativeButton("Close", null)
                .show();
    }

    // ------------------------------------------------------------------ shared panel frame

    /** A dark full-screen panel with a title and a Back button. Returns the content column. */
    private static LinearLayout frame(MeetingActivity a, String title) {
        LinearLayout root = a.rootLayout();
        root.removeAllViews();
        root.setBackgroundColor(Ui.INK);
        int pad = Ui.dp(a, 12);
        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setPadding(pad, pad, pad, pad / 2);
        Button back = Ui.button(a, "Back", false);
        back.setOnClickListener(v -> a.closePanel());
        top.addView(back);
        TextView t = Ui.text(a, title, 20, Ui.PAPER, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        tlp.leftMargin = pad;
        top.addView(t, tlp);
        root.addView(top);
        return root;
    }

    private static TextView line(Context c, String text, int color, float sp, boolean bold) {
        TextView t = Ui.text(c, text, sp, color, bold);
        int p = Ui.dp(c, 8);
        t.setPadding(p, p / 2, p, p / 2);
        return t;
    }

    private static GradientDrawable box(Context c, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(Ui.dp(c, 12));
        g.setColor(color);
        return g;
    }

    // ------------------------------------------------------------------ chat

    static void showChat(MeetingActivity a, MeetingSession s) {
        s.unreadChat = 0;
        LinearLayout root = frame(a, "Chat");
        int pad = Ui.dp(a, 12);

        ScrollView scroll = new ScrollView(a);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, 0, pad, 0);
        if (s.chat.isEmpty()) {
            list.addView(line(a, "No messages yet. Say hello!", SOFT_TEXT, 14, false));
        }
        for (MeetingSession.ChatLine c : s.chat) {
            boolean mine = c.from == s.myId;
            String who = mine ? "You" : c.fromName;
            String privacy = "";
            if (c.target >= 0) {
                privacy = mine ? "  (private to " + s.nameOf(c.target) + ")" : "  (private to you)";
            }
            TextView head = line(a, who + privacy, c.target >= 0 ? Ui.TEAL : SOFT_TEXT, 12, true);
            TextView body = line(a, c.text, Ui.PAPER, 15, false);
            body.setTextIsSelectable(true);
            LinearLayout bubble = new LinearLayout(a);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setBackground(box(a, mine ? 0xFF3A2F99 : PANEL_BG));
            bubble.addView(head);
            bubble.addView(body);
            LinearLayout.LayoutParams blp = Ui.wide(a, 8);
            if (mine) blp.leftMargin = Ui.dp(a, 48);
            else blp.rightMargin = Ui.dp(a, 48);
            list.addView(bubble, blp);
        }
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));

        LinearLayout bottom = new LinearLayout(a);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(pad, pad / 2, pad, pad);
        if (!s.canChat()) {
            bottom.addView(line(a, "The host has limited chat to hosts and co-hosts.", SOFT_TEXT, 14, false));
            root.addView(bottom);
            return;
        }
        Button to = Ui.button(a, "To: " + (a.chatTarget >= 0 ? s.nameOf(a.chatTarget) + " (private)" : "Everyone"), false);
        to.setOnClickListener(v -> pickRecipient(a, s));
        bottom.addView(to);
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        EditText input = Ui.input(a, "Type a message", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText(a.chatDraft);
        input.setBackgroundColor(Ui.PAPER);
        row.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button send = Ui.button(a, "Send", true);
        send.setOnClickListener(v -> {
            String text = input.getText().toString();
            if (text.trim().isEmpty()) return;
            int target = a.chatTarget;
            s.sendChat(target, text);
            a.chatDraft = "";
            input.setText("");
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.dp(a, 8);
        row.addView(send, slp);
        bottom.addView(row, Ui.wide(a, 8));
        root.addView(bottom);
        a.chatInput = input;
    }

    private static void pickRecipient(MeetingActivity a, MeetingSession s) {
        List<String> names = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        names.add("Everyone");
        ids.add(-1);
        for (Room.Person p : s.people) {
            if (p.id == s.myId) continue;
            names.add(p.name + (p.role().isEmpty() ? "" : " (" + p.role() + ")"));
            ids.add(p.id);
        }
        new AlertDialog.Builder(a)
                .setTitle("Send to")
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    a.chatTarget = ids.get(which);
                    a.keepChatDraft();
                    showChat(a, s);
                })
                .show();
    }

    // ------------------------------------------------------------------ participants and host controls

    static void showPeople(MeetingActivity a, MeetingSession s) {
        LinearLayout root = frame(a, "Participants (" + s.people.size() + ")");
        int pad = Ui.dp(a, 12);
        ScrollView scroll = new ScrollView(a);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, 0, pad, pad);

        if (s.amMod()) {
            col.addView(line(a, "HOST CONTROLS", Ui.TEAL, 13, true));
            col.addView(toggle(a, "Lock meeting (nobody new can join)", s.flag(Room.F_LOCKED),
                    on -> s.host(Room.HC_LOCK, -1, on)));
            col.addView(toggle(a, "Waiting room (approve people before they join)", s.flag(Room.F_WAITING_ROOM),
                    on -> s.host(Room.HC_WAITING, -1, on)));
            col.addView(toggle(a, "Only hosts can chat", s.flag(Room.F_CHAT_LOCKED),
                    on -> s.host(Room.HC_CHAT_LOCK, -1, on)));
            col.addView(toggle(a, "Only hosts can share and draw", s.flag(Room.F_SHARE_LOCKED),
                    on -> s.host(Room.HC_SHARE_LOCK, -1, on)));
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button muteAll = Ui.button(a, "Mute all", false);
            muteAll.setOnClickListener(v -> {
                s.host(Room.HC_MUTE_ALL, -1, true);
                Toast.makeText(a, "Everyone else was muted.", Toast.LENGTH_SHORT).show();
            });
            Button lower = Ui.button(a, "Lower all hands", false);
            lower.setOnClickListener(v -> s.host(Room.HC_LOWER_HANDS, -1, true));
            row.addView(muteAll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            llp.leftMargin = Ui.dp(a, 8);
            row.addView(lower, llp);
            col.addView(row, Ui.wide(a, 8));

            if (!s.waitList.isEmpty()) {
                col.addView(line(a, "WAITING TO JOIN (" + s.waitList.size() + ")", Ui.TEAL, 13, true), Ui.wide(a, 16));
                Button admitAll = Ui.button(a, "Admit everyone", true);
                admitAll.setOnClickListener(v -> s.host(Room.HC_ADMIT_ALL, -1, true));
                col.addView(admitAll, Ui.wide(a, 4));
                for (Room.Waiting w : s.waitList) {
                    LinearLayout wr = new LinearLayout(a);
                    wr.setOrientation(LinearLayout.HORIZONTAL);
                    wr.setBackground(box(a, PANEL_BG));
                    TextView n = line(a, w.name, Ui.PAPER, 15, true);
                    n.setGravity(Gravity.CENTER_VERTICAL);
                    wr.addView(n, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
                    Button admit = Ui.button(a, "Admit", true);
                    admit.setOnClickListener(v -> s.host(Room.HC_ADMIT, w.id, true));
                    Button deny = Ui.button(a, "Deny", false);
                    deny.setOnClickListener(v -> s.host(Room.HC_DENY, w.id, true));
                    wr.addView(admit);
                    wr.addView(deny);
                    col.addView(wr, Ui.wide(a, 6));
                }
            }
        }

        col.addView(line(a, "IN THE MEETING", Ui.TEAL, 13, true), Ui.wide(a, 16));
        for (Room.Person p : s.people) {
            StringBuilder sb = new StringBuilder(p.name);
            if (p.id == s.myId) sb.append(" (you)");
            if (!p.role().isEmpty()) sb.append(" · ").append(p.role());
            StringBuilder status = new StringBuilder(Room.KIND_WINDOWS.equals(p.kind) ? "PC" : "Phone");
            status.append(p.micOn ? " · mic on" : " · muted");
            if (p.cameraOn) status.append(" · camera");
            if (p.sharing) status.append(" · sharing");
            if (p.hand) status.append(" · ✋ hand raised");
            LinearLayout pr = new LinearLayout(a);
            pr.setOrientation(LinearLayout.VERTICAL);
            pr.setBackground(box(a, s.speaking.contains(p.id) ? 0xFF1F4F5C : PANEL_BG));
            pr.addView(line(a, sb.toString(), Ui.PAPER, 15, true));
            pr.addView(line(a, status.toString(), SOFT_TEXT, 13, false));
            if (p.id != s.myId) pr.setOnClickListener(v -> personActions(a, s, p));
            col.addView(pr, Ui.wide(a, 6));
        }
        if (!s.amMod()) {
            col.addView(line(a, "Tap a person to send them a private message.", SOFT_TEXT, 13, false), Ui.wide(a, 10));
        }
        scroll.addView(col);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    interface OnToggle {
        void set(boolean on);
    }

    private static View toggle(MeetingActivity a, String label, boolean on, OnToggle t) {
        Button b = Ui.button(a, (on ? "ON  · " : "OFF · ") + label, on);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setOnClickListener(v -> t.set(!on));
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(b, Ui.wide(a, 6));
        return wrap;
    }

    private static void personActions(MeetingActivity a, MeetingSession s, Room.Person p) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add("Send a private message");
        actions.add(() -> {
            a.chatTarget = p.id;
            a.openPanel(CHAT);
        });
        boolean canModerate = s.amMod() && !p.host && (s.amHost() || !p.cohost);
        if (canModerate) {
            if (p.micOn) {
                labels.add("Mute " + p.name);
                actions.add(() -> s.host(Room.HC_MUTE, p.id, true));
            }
            if (p.sharing) {
                labels.add("Stop their screen sharing");
                actions.add(() -> s.host(Room.HC_STOP_SHARE, p.id, true));
            }
            if (s.amHost()) {
                labels.add(s.webinar() ? (p.cohost ? "Move back to the audience" : "Make panelist (can talk and share)")
                        : p.cohost ? "Remove co-host role" : "Make co-host");
                actions.add(() -> s.host(Room.HC_COHOST, p.id, !p.cohost));
            }
            labels.add("Remove from meeting");
            actions.add(() -> new AlertDialog.Builder(a)
                    .setTitle("Remove " + p.name + "?")
                    .setMessage("They will be disconnected from the meeting.")
                    .setPositiveButton("Remove", (d, w) -> s.host(Room.HC_REMOVE, p.id, true))
                    .setNegativeButton("Cancel", null)
                    .show());
        }
        new AlertDialog.Builder(a)
                .setTitle(p.name)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("Close", null)
                .show();
    }

    // ------------------------------------------------------------------ breakout rooms

    static void showBreakout(MeetingActivity a, MeetingSession s) {
        int count = s.roomCount();
        if (count == 0) {
            String[] choices = new String[Room.MAX_BREAKOUT_ROOMS - 1];
            for (int i = 0; i < choices.length; i++) choices[i] = (i + 2) + " rooms";
            new AlertDialog.Builder(a)
                    .setTitle("Open breakout rooms")
                    .setItems(choices, (d, which) -> {
                        s.openBreakout(which + 2);
                        Toast.makeText(a, "Rooms opened. Everyone except hosts was spread across them.",
                                Toast.LENGTH_LONG).show();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        String[] items = {"Move someone to a room", "Visit a room", "Message to all rooms", "Close all rooms"};
        new AlertDialog.Builder(a)
                .setTitle(count + " breakout rooms are open")
                .setItems(items, (d, which) -> {
                    if (which == 0) pickPersonForRoom(a, s, count);
                    else if (which == 1) pickRoom(a, s, s.myId, count);
                    else if (which == 2) messageRooms(a, s);
                    else s.closeBreakout();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private static void pickPersonForRoom(MeetingActivity a, MeetingSession s, int count) {
        List<String> names = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        for (Room.Person p : s.people) {
            if (p.host && p.id != s.myId) continue;
            names.add(p.name + " · " + (p.room == 0 ? "Main room" : "Room " + p.room));
            ids.add(p.id);
        }
        new AlertDialog.Builder(a)
                .setTitle("Move who?")
                .setItems(names.toArray(new String[0]), (d, which) -> pickRoom(a, s, ids.get(which), count))
                .show();
    }

    private static void pickRoom(MeetingActivity a, MeetingSession s, int personId, int count) {
        String[] rooms = new String[count + 1];
        rooms[0] = "Main room";
        for (int i = 1; i <= count; i++) rooms[i] = "Room " + i;
        new AlertDialog.Builder(a)
                .setTitle("Choose a room")
                .setItems(rooms, (d, which) -> s.moveToRoom(personId, which))
                .show();
    }

    private static void messageRooms(MeetingActivity a, MeetingSession s) {
        EditText input = Ui.input(a, "Message, e.g. 5 minutes left", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        new AlertDialog.Builder(a)
                .setTitle("Message to all rooms")
                .setView(input)
                .setPositiveButton("Send", (d, w) -> s.messageAllRooms(input.getText().toString()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ------------------------------------------------------------------ polls

    static void startPoll(MeetingActivity a, MeetingSession s) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(a, 16);
        col.setPadding(pad, pad / 2, pad, 0);
        EditText question = Ui.input(a, "Question", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        col.addView(question);
        List<EditText> options = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            EditText o = Ui.input(a, "Answer " + (i + 1) + (i >= 2 ? " (optional)" : ""),
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            options.add(o);
            col.addView(o);
        }
        new AlertDialog.Builder(a)
                .setTitle("Start a poll")
                .setView(col)
                .setPositiveButton("Start", (d, w) -> {
                    String q = question.getText().toString().trim();
                    List<String> opts = new ArrayList<>();
                    for (EditText o : options) {
                        String t = o.getText().toString().trim();
                        if (!t.isEmpty()) opts.add(t);
                    }
                    if (q.isEmpty() || opts.size() < 2) {
                        Toast.makeText(a, "A poll needs a question and at least two answers.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    s.startPoll(q, opts);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    static void showPoll(MeetingActivity a, MeetingSession s, Room.Poll p) {
        boolean canVote = p.open && !s.votedPolls.contains(p.id);
        if (canVote) {
            new AlertDialog.Builder(a)
                    .setTitle("Poll: " + p.question)
                    .setItems(p.options, (d, which) -> {
                        s.vote(p.id, which);
                        Toast.makeText(a, "Vote sent.", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Later", null)
                    .show();
            return;
        }
        int total = 0;
        for (int c : p.counts) total += c;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.options.length; i++) {
            int c = i < p.counts.length ? p.counts[i] : 0;
            int pct = total == 0 ? 0 : Math.round(100f * c / total);
            sb.append(p.options[i]).append(":  ").append(c).append(c == 1 ? " vote" : " votes")
                    .append(" (").append(pct).append("%)\n");
        }
        sb.append("\n").append(p.open ? "The poll is still open." : "The poll has ended.");
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle("Results: " + p.question)
                .setMessage(sb.toString())
                .setPositiveButton("OK", null);
        if (p.open && s.amMod()) {
            b.setNegativeButton("End poll", (d, w) -> s.host(Room.HC_POLL_END, -1, true));
        }
        b.show();
    }

    // ------------------------------------------------------------------ whiteboard

    static final int[] COLORS = {0xFF14112E, 0xFFD93A3A, 0xFF2B6CF0, 0xFF1E9E5A, 0xFFF29D1E};
    static final String[] COLOR_NAMES = {"Black", "Red", "Blue", "Green", "Orange"};

    static void showBoard(MeetingActivity a, MeetingSession s) {
        LinearLayout root = frame(a, "Whiteboard");
        BoardView board = new BoardView(a, s);
        a.boardView = board;
        root.addView(board, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout tools = new LinearLayout(a);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        int pad = Ui.dp(a, 10);
        tools.setPadding(pad, pad, pad, pad);
        boolean canDraw = s.canShare();
        if (canDraw) {
            Button color = Ui.button(a, "Color: " + COLOR_NAMES[a.boardColor], false);
            color.setOnClickListener(v -> new AlertDialog.Builder(a)
                    .setTitle("Pen color")
                    .setItems(COLOR_NAMES, (d, which) -> {
                        a.boardColor = which;
                        color.setText("Color: " + COLOR_NAMES[which]);
                    })
                    .show());
            tools.addView(color, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            TextView t = Ui.text(a, "Only hosts can draw right now.", 14, SOFT_TEXT, false);
            tools.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        if (s.amMod()) {
            Button clear = Ui.button(a, "Clear for all", false);
            clear.setOnClickListener(v -> s.host(Room.HC_WB_CLEAR, -1, true));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = Ui.dp(a, 8);
            tools.addView(clear, clp);
        }
        root.addView(tools);
        s.refreshBoard();
    }

    /** A 16:9 white board, the same shape as on Windows. Points are stored 0..1. */
    static final class BoardView extends View {
        private final MeetingActivity a;
        private final MeetingSession s;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<Float> current = new ArrayList<>();

        BoardView(MeetingActivity a, MeetingSession s) {
            super(a);
            this.a = a;
            this.s = s;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        private float[] board() {
            float w = getWidth() - 24;
            float h = getHeight() - 24;
            float bw = Math.min(w, h * 16f / 9f);
            float bh = bw * 9f / 16f;
            return new float[]{(getWidth() - bw) / 2f, (getHeight() - bh) / 2f, bw, bh};
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawColor(Ui.INK);
            float[] r = board();
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setColor(0xFFFFFFFF);
            c.drawRect(r[0], r[1], r[0] + r[2], r[1] + r[3], fill);
            for (Room.Stroke st : s.strokes) draw(c, r, st.points, st.color, st.width);
            if (current.size() >= 2) {
                float[] pts = new float[current.size()];
                for (int i = 0; i < pts.length; i++) pts[i] = current.get(i);
                draw(c, r, pts, COLORS[a.boardColor], 0.004f);
            }
        }

        private void draw(Canvas c, float[] r, float[] pts, int color, float width) {
            if (pts.length < 2) return;
            paint.setColor(color | 0xFF000000);
            paint.setStrokeWidth(Math.max(2f, width * r[2]));
            Path path = new Path();
            path.moveTo(r[0] + pts[0] * r[2], r[1] + pts[1] * r[3]);
            for (int i = 2; i + 1 < pts.length; i += 2) path.lineTo(r[0] + pts[i] * r[2], r[1] + pts[i + 1] * r[3]);
            if (pts.length == 4 && pts[0] == pts[2] && pts[1] == pts[3]) {
                path.lineTo(r[0] + pts[0] * r[2] + 0.5f, r[1] + pts[1] * r[3]);
            }
            c.drawPath(path, paint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!s.canShare()) return true;
            float[] r = board();
            if (r[2] <= 0 || r[3] <= 0) return true;
            float x = Room.clamp01((e.getX() - r[0]) / r[2]);
            float y = Room.clamp01((e.getY() - r[1]) / r[3]);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    current.clear();
                    current.add(x);
                    current.add(y);
                    break;
                case MotionEvent.ACTION_MOVE: {
                    int n = current.size();
                    if (n >= 2) {
                        float dx = (x - current.get(n - 2)) * r[2];
                        float dy = (y - current.get(n - 1)) * r[3];
                        if (dx * dx + dy * dy < 9) return true;
                    }
                    current.add(x);
                    current.add(y);
                    break;
                }
                case MotionEvent.ACTION_UP: {
                    if (current.size() >= 2) {
                        float[] pts = new float[current.size()];
                        for (int i = 0; i < pts.length; i++) pts[i] = current.get(i);
                        if (pts.length == 2) pts = new float[]{pts[0], pts[1], pts[0], pts[1]};
                        int per = Room.MAX_STROKE_POINTS * 2;
                        for (int start = 0; start < pts.length - 2; start += per - 2) {
                            int end = Math.min(pts.length, start + per);
                            s.draw(COLORS[a.boardColor], 0.004f, java.util.Arrays.copyOfRange(pts, start, end));
                        }
                    }
                    current.clear();
                    break;
                }
                default:
                    break;
            }
            invalidate();
            return true;
        }
    }
}
