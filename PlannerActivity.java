package app.kindesk;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.util.Calendar;
import java.util.List;

/** Schedule meetings, see meeting history and reports, and (optionally) sign in to sync them. */
public class PlannerActivity extends Activity {

    private static final int[] LENGTHS = {15, 30, 45, 60, 90, 120, 180};

    private LinearLayout root;
    private LinearLayout body;
    private String tab = "schedule";
    private Planner planner;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        planner = Planner.open(folder());
        String wanted = getIntent().getStringExtra("tab");
        if ("account".equals(wanted) || "history".equals(wanted)) tab = wanted;
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.PAPER);
        setContentView(root);
        Ui.fitSystemBars(this, Ui.VIOLET);
        show();
        Account.syncSoon(folder(), planner, status -> runOnUiThread(this::show));
    }

    private File folder() {
        return getFilesDir();
    }

    private String server() {
        String s = getSharedPreferences("kindesk", MODE_PRIVATE).getString("server", "");
        return s == null || s.trim().isEmpty() ? Room.DEFAULT_SERVER : s;
    }

    private void changed() {
        Planner.saveShared();
        ReminderReceiver.schedule(this);
        Account.syncSoon(folder(), planner, status -> runOnUiThread(this::show));
        show();
    }

    // ------------------------------------------------------------------ frame

    private void show() {
        root.removeAllViews();
        int pad = Ui.dp(this, 16);

        root.addView(Ui.header(this, Lang.t("Schedule"), Lang.t("Meetings, reminders, history and your account")));
        LinearLayout tabs = Ui.segments(this);
        tabs.addView(tabButton(Lang.t("Schedule"), "schedule"), segWeight());
        tabs.addView(tabButton(Lang.t("History"), "history"), segWeight());
        tabs.addView(tabButton(Lang.t("Account"), "account"), segWeight());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(pad, pad, pad, Ui.dp(this, 4));
        root.addView(tabs, tlp);

        ScrollView scroll = new ScrollView(this);
        body = Ui.column(this);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        if ("history".equals(tab)) showHistory();
        else if ("account".equals(tab)) showAccount();
        else showSchedule();
    }

    private View tabButton(String label, String name) {
        TextView b = Ui.segment(this, label, name.equals(tab));
        b.setOnClickListener(v -> {
            tab = name;
            show();
        });
        return b;
    }

    private LinearLayout.LayoutParams segWeight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        return lp;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.card(this));
        int p = Ui.dp(this, 14);
        c.setPadding(p, p, p, p);
        return c;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private Button small(String label, boolean primary, View.OnClickListener l) {
        Button b = Ui.button(this, label, primary);
        b.setTextSize(13);
        b.setOnClickListener(l);
        return b;
    }

    // ------------------------------------------------------------------ schedule

    private void showSchedule() {
        body.addView(Ui.text(this, "Scheduled meetings", 24, Ui.INK, true));
        body.addView(Ui.text(this, "Each meeting keeps the same link, so you can send it in advance. "
                + "You get a reminder 10 minutes before.", 14, Ui.MUTED, false), Ui.wide(this, 4));
        Button add = Ui.button(this, "+ Schedule a meeting", true);
        add.setOnClickListener(v -> editMeeting(null));
        body.addView(add, Ui.wide(this, 14));

        long now = System.currentTimeMillis();
        List<Object[]> up = planner.upcoming(now);
        if (up.isEmpty()) {
            body.addView(Ui.text(this, "Nothing scheduled yet.", 15, Ui.MUTED, false), Ui.wide(this, 18));
        }
        for (Object[] item : up) {
            Planner.Meeting m = (Planner.Meeting) item[0];
            long start = (Long) item[1];
            LinearLayout c = card();
            boolean live = start <= now;
            c.addView(Ui.text(this, (live ? "● Now · " : "") + m.title, 18, live ? Ui.VIOLET : Ui.INK, true));
            String sub = Planner.when(start) + " · " + m.minutes + " min";
            if (m.repeat != Planner.REPEAT_NONE) sub += "\n" + Planner.REPEAT_NAMES[m.repeat];
            c.addView(Ui.text(this, sub, 14, Ui.MUTED, false));
            c.addView(Ui.text(this, "Code " + m.code, 13, Ui.VIOLET, true));
            if (!m.note.isEmpty()) c.addView(Ui.text(this, m.note, 14, Ui.MUTED, false));
            LinearLayout r = row();
            r.addView(small("Start", true, v -> startMeeting(m, true)), weight());
            r.addView(small("Join", false, v -> startMeeting(m, false)), weight());
            r.addView(small("Invite", false, v -> invite(m, start)), weight());
            r.addView(small("Edit", false, v -> editMeeting(m)), weight());
            c.addView(r, Ui.wide(this, 8));
            body.addView(c, Ui.wide(this, 12));
        }

        List<Planner.Meeting> past = planner.past(now);
        if (!past.isEmpty()) {
            body.addView(Ui.text(this, "PAST", 13, Ui.VIOLET, true), Ui.wide(this, 24));
            int n = 0;
            for (Planner.Meeting m : past) {
                if (n++ >= 10) break;
                TextView t = Ui.text(this, m.title + " · " + Planner.when(m.start), 14, Ui.MUTED, false);
                t.setOnClickListener(v -> editMeeting(m));
                body.addView(t, Ui.wide(this, 6));
            }
        }
    }

    private void startMeeting(Planner.Meeting m, boolean host) {
        Intent i = new Intent(this, MeetingActivity.class);
        i.putExtra(host ? MeetingActivity.EXTRA_START_CODE : MeetingActivity.EXTRA_JOIN_CODE, m.code);
        startActivity(i);
    }

    private void invite(Planner.Meeting m, long start) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "Kindesk meeting: " + m.title);
        send.putExtra(Intent.EXTRA_TEXT, Planner.inviteText(server(), m, start));
        startActivity(Intent.createChooser(send, "Send the invitation"));
    }

    /** Adds a meeting (m == null) or changes one. */
    private void editMeeting(Planner.Meeting m) {
        boolean isNew = m == null;
        LinearLayout f = Ui.column(this);
        EditText title = Ui.input(this, "Title, e.g. Class 10 Maths", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        f.addView(title);

        Calendar when = Calendar.getInstance();
        if (isNew) {
            when.add(Calendar.HOUR_OF_DAY, 1);
            when.set(Calendar.MINUTE, 0);
            when.set(Calendar.SECOND, 0);
            when.set(Calendar.MILLISECOND, 0);
        } else {
            title.setText(m.title);
            when.setTimeInMillis(m.start);
        }
        Button whenBtn = Ui.button(this, Planner.when(when.getTimeInMillis()), false);
        whenBtn.setOnClickListener(v -> new DatePickerDialog(this, (dp, y, mo, d) -> {
            when.set(y, mo, d);
            new TimePickerDialog(this, (tp, h, min) -> {
                when.set(Calendar.HOUR_OF_DAY, h);
                when.set(Calendar.MINUTE, min);
                whenBtn.setText(Planner.when(when.getTimeInMillis()));
            }, when.get(Calendar.HOUR_OF_DAY), when.get(Calendar.MINUTE), false).show();
        }, when.get(Calendar.YEAR), when.get(Calendar.MONTH), when.get(Calendar.DAY_OF_MONTH)).show());
        f.addView(whenBtn, Ui.wide(this, 10));

        Spinner length = new Spinner(this);
        String[] lengthNames = new String[LENGTHS.length];
        int pick = 1;
        for (int i = 0; i < LENGTHS.length; i++) {
            lengthNames[i] = Planner.duration(LENGTHS[i]);
            if (!isNew && LENGTHS[i] == m.minutes) pick = i;
        }
        length.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, lengthNames));
        length.setSelection(pick);
        f.addView(Ui.text(this, "Length", 13, Ui.VIOLET, true), Ui.wide(this, 10));
        f.addView(length);

        Spinner repeat = new Spinner(this);
        repeat.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, Planner.REPEAT_NAMES));
        if (!isNew) repeat.setSelection(m.repeat);
        f.addView(Ui.text(this, "Repeat", 13, Ui.VIOLET, true), Ui.wide(this, 10));
        f.addView(repeat);

        EditText note = Ui.input(this, "Agenda or note (optional)", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (!isNew) note.setText(m.note);
        f.addView(note, Ui.wide(this, 10));

        CheckBox remind = new CheckBox(this);
        remind.setText("Remind me 10 minutes before");
        remind.setChecked(isNew || m.remind);
        f.addView(remind, Ui.wide(this, 6));

        ScrollView sv = new ScrollView(this);
        sv.addView(f);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(isNew ? "Schedule a meeting" : "Change meeting")
                .setView(sv)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(isNew ? "Schedule" : "Save", (d, w) -> {
                    int minutes = LENGTHS[length.getSelectedItemPosition()];
                    Planner.Meeting target;
                    if (isNew) {
                        target = planner.schedule(title.getText().toString(), when.getTimeInMillis(), minutes,
                                repeat.getSelectedItemPosition(), note.getText().toString());
                    } else {
                        target = m;
                        synchronized (planner) {
                            m.title = title.getText().toString();
                            m.start = when.getTimeInMillis();
                            m.minutes = minutes;
                            m.repeat = repeat.getSelectedItemPosition();
                            m.note = note.getText().toString();
                        }
                    }
                    synchronized (planner) {
                        target.remind = remind.isChecked();
                    }
                    planner.update(target);
                    if (target.remind) askForNotifications();
                    changed();
                    if (isNew) {
                        long next = Planner.nextStart(target, System.currentTimeMillis());
                        invite(target, next >= 0 ? next : target.start);
                    }
                });
        if (!isNew) {
            b.setNeutralButton("Delete", (d, w) -> new AlertDialog.Builder(this)
                    .setMessage("Delete \"" + m.title + "\"? The link will stop being listed here.")
                    .setPositiveButton("Delete", (d2, w2) -> {
                        planner.delete(m);
                        changed();
                    })
                    .setNegativeButton("Keep", null)
                    .show());
        }
        b.show();
    }

    private void askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
    }

    // ------------------------------------------------------------------ history and reports

    private void showHistory() {
        body.addView(Ui.text(this, "History & reports", 24, Ui.INK, true));
        body.addView(Ui.text(this, "Kept on this phone. Only names, times and counts — never screens, voices "
                + "or chat text.", 14, Ui.MUTED, false), Ui.wide(this, 4));

        LinearLayout sum = card();
        sum.addView(Ui.text(this, planner.summary(30, System.currentTimeMillis()), 15, Ui.INK, false));
        body.addView(sum, Ui.wide(this, 12));

        LinearLayout r = row();
        r.addView(small("Export (CSV)", false, v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "Kindesk meeting history (CSV)");
            send.putExtra(Intent.EXTRA_TEXT, planner.csv());
            startActivity(Intent.createChooser(send, "Send the history"));
        }), weight());
        r.addView(small("Clear all", false, v -> new AlertDialog.Builder(this)
                .setMessage("Delete all meeting history on this phone" + (Account.load(folder()) != null
                        ? " and on your other signed-in devices?" : "?"))
                .setPositiveButton("Delete", (d, w) -> {
                    planner.clearHistory();
                    changed();
                })
                .setNegativeButton("Keep", null)
                .show()), weight());
        body.addView(r, Ui.wide(this, 8));

        List<Planner.Visit> visits = planner.visits();
        if (visits.isEmpty()) {
            body.addView(Ui.text(this, "No meetings yet.", 15, Ui.MUTED, false), Ui.wide(this, 18));
        }
        int n = 0;
        for (Planner.Visit v : visits) {
            if (n++ >= 100) break;
            LinearLayout c = card();
            c.addView(Ui.text(this, v.title, 16, Ui.INK, true));
            c.addView(Ui.text(this, Planner.when(v.joined) + " · " + Planner.duration(v.minutes()) + " · "
                    + v.attendees.size() + " people" + (v.host ? " · hosted" : ""), 13, Ui.MUTED, false));
            c.setOnClickListener(x -> new AlertDialog.Builder(this)
                    .setTitle("Meeting report")
                    .setMessage(Planner.report(v))
                    .setPositiveButton("OK", null)
                    .setNeutralButton("Share", (d, w) -> {
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType("text/plain");
                        send.putExtra(Intent.EXTRA_TEXT, Planner.report(v));
                        startActivity(Intent.createChooser(send, "Send the report"));
                    })
                    .setNegativeButton("Delete", (d, w) -> {
                        planner.deleteVisit(v);
                        changed();
                    })
                    .show());
            body.addView(c, Ui.wide(this, 10));
        }
    }

    // ------------------------------------------------------------------ account

    private void showAccount() {
        Account a = Account.load(folder());
        body.addView(Ui.text(this, "Kindesk account", 24, Ui.INK, true));
        if (a != null) {
            LinearLayout c = card();
            c.addView(Ui.text(this, "Signed in as", 13, Ui.MUTED, false));
            c.addView(Ui.text(this, a.email, 18, Ui.INK, true));
            c.addView(Ui.text(this, a.lastStatus.isEmpty() ? "Not synced yet" : a.lastStatus, 13, Ui.MUTED, false));
            body.addView(c, Ui.wide(this, 12));
            Button sync = Ui.button(this, "Sync now", true);
            sync.setOnClickListener(v -> {
                sync.setEnabled(false);
                sync.setText("Syncing…");
                Account.syncSoon(folder(), planner, status -> runOnUiThread(() -> {
                    Toast.makeText(this, status, Toast.LENGTH_LONG).show();
                    show();
                }));
            });
            body.addView(sync, Ui.wide(this, 12));
            Button out = Ui.button(this, "Sign out of this phone", false);
            out.setOnClickListener(v -> background(() -> {
                a.signOut();
                return "Signed out. Your meetings stay on this phone.";
            }));
            body.addView(out, Ui.wide(this, 10));
            Button del = Ui.button(this, "Delete my account", false);
            del.setOnClickListener(v -> {
                EditText pw = Ui.input(this, "Password", InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                new AlertDialog.Builder(this)
                        .setTitle("Delete account?")
                        .setMessage("This removes your account and its saved data from the Kindesk server. "
                                + "Meetings and history stay on this phone.")
                        .setView(pw)
                        .setPositiveButton("Delete", (d, w) -> background(() -> {
                            a.deleteAccount(pw.getText().toString());
                            return "Account deleted.";
                        }))
                        .setNegativeButton("Cancel", null)
                        .show();
            });
            body.addView(del, Ui.wide(this, 10));
        } else {
            body.addView(Ui.text(this, "Optional. Sign in to keep your scheduled meetings and history the same "
                    + "on your phone and your computer.", 15, Ui.MUTED, false), Ui.wide(this, 4));
            EditText email = Ui.boxed(Ui.input(this, "Email", InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS));
            body.addView(email, Ui.wide(this, 16));
            EditText pw = Ui.boxed(Ui.input(this, "Password (at least 8 characters)", InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD));
            body.addView(pw, Ui.wide(this, 8));
            Button in = Ui.button(this, "Sign in", true);
            in.setOnClickListener(v -> background(() -> {
                Account acc = Account.signIn(server(), email.getText().toString(), pw.getText().toString(), folder());
                return "Signed in. " + acc.sync(planner);
            }));
            body.addView(in, Ui.wide(this, 14));
            Button up = Ui.button(this, "Create account", false);
            up.setOnClickListener(v -> background(() -> {
                Account acc = Account.signUp(server(), email.getText().toString(), pw.getText().toString(), folder());
                return "Account created. " + acc.sync(planner);
            }));
            body.addView(up, Ui.wide(this, 10));
        }
        TextView note = Ui.text(this, "How your data is protected:\n"
                + "• Your email and password never leave this phone. The server gets only a one-way number "
                + "and a key made from them.\n"
                + "• Your meetings and history are locked on this phone with your password before upload. "
                + "The Kindesk server cannot read them.\n"
                + "• Because of this, a forgotten password cannot be reset. Your data is still safe on this phone; "
                + "make a new account to sync again.", 13, Ui.MUTED, false);
        note.setBackground(Ui.card(this));
        int p = Ui.dp(this, 14);
        note.setPadding(p, p, p, p);
        body.addView(note, Ui.wide(this, 20));
    }

    interface Job {
        String run() throws IOException;
    }

    /** Runs slow account work off the screen thread, then shows the result. */
    private void background(Job job) {
        Toast.makeText(this, "Please wait…", Toast.LENGTH_SHORT).show();
        Thread t = new Thread(() -> {
            String msg;
            try {
                msg = job.run();
            } catch (IOException | RuntimeException e) {
                msg = e.getMessage() == null ? "Something went wrong." : e.getMessage();
            }
            String m = msg;
            runOnUiThread(() -> {
                Toast.makeText(this, m, Toast.LENGTH_LONG).show();
                ReminderReceiver.schedule(this);
                show();
            });
        }, "kindesk-account");
        t.setDaemon(true);
        t.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Planner.saveShared();
    }
}
