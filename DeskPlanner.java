package app.kindesk;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerDateModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;

/** Windows: scheduled meetings, history and reports, and the optional account. */
final class DeskPlanner extends JFrame {

    private static final int[] LENGTHS = {15, 30, 45, 60, 90, 120, 180};
    private static DeskPlanner openWindow;
    private static Timer reminderTimer;

    private final JFrame owner;
    private final Planner planner = Planner.open(DeskApp.dataFolder());
    private final JTabbedPane tabs = new JTabbedPane();

    static void open(JFrame owner) {
        if (openWindow != null && openWindow.isDisplayable()) {
            openWindow.toFront();
            openWindow.refresh();
            return;
        }
        openWindow = new DeskPlanner(owner);
        openWindow.setVisible(true);
    }

    private DeskPlanner(JFrame owner) {
        super("Kindesk · Schedule, history & account");
        this.owner = owner;
        setIconImages(DeskApp.logoIcons());
        setSize(720, 640);
        setLocationRelativeTo(owner);
        tabs.setFont(DeskApp.font(Font.BOLD, 13));
        setContentPane(tabs);
        refresh();
        Account.syncSoon(DeskApp.dataFolder(), planner, status -> SwingUtilities.invokeLater(this::refresh));
    }

    private void refresh() {
        int at = Math.max(0, tabs.getSelectedIndex());
        tabs.removeAll();
        tabs.addTab("Schedule", scroll(schedulePanel()));
        tabs.addTab("History & reports", scroll(historyPanel()));
        tabs.addTab("Account", scroll(accountPanel()));
        tabs.setSelectedIndex(Math.min(at, 2));
    }

    private void changed() {
        Planner.saveShared();
        Account.syncSoon(DeskApp.dataFolder(), planner, status -> SwingUtilities.invokeLater(this::refresh));
        refresh();
    }

    // ------------------------------------------------------------------ small building blocks

    private static JScrollPane scroll(JComponent c) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(null);
        sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        return sp;
    }

    private static JPanel column() {
        JPanel p = new JPanel();
        p.setBackground(DeskApp.PAPER);
        p.setBorder(new EmptyBorder(18, 22, 18, 22));
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        return p;
    }

    private static JComponent left(JComponent c) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(c, BorderLayout.WEST);
        p.setAlignmentX(0f);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height + 4));
        return p;
    }

    private static JLabel wrap(String text, int size, Color color) {
        String html = text.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>");
        JLabel l = new JLabel("<html><div style='width:520px'>" + html + "</div></html>");
        l.setFont(DeskApp.font(Font.PLAIN, size));
        l.setForeground(color);
        return l;
    }

    private static JPanel card() {
        JPanel c = new JPanel();
        c.setLayout(new BoxLayout(c, BoxLayout.Y_AXIS));
        c.setBackground(Color.WHITE);
        c.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(DeskApp.SOFT, 1, true),
                new EmptyBorder(12, 14, 12, 14)));
        c.setAlignmentX(0f);
        return c;
    }

    private static JButton btn(String text, boolean primary, Runnable r) {
        JButton b = DeskApp.button(text, primary ? DeskApp.VIOLET : DeskApp.SOFT,
                primary ? DeskApp.PAPER : DeskApp.VIOLET);
        b.setFont(DeskApp.font(Font.BOLD, 12));
        b.addActionListener(e -> r.run());
        return b;
    }

    private static JPanel buttons(JButton... bs) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        row.setOpaque(false);
        for (JButton b : bs) row.add(b);
        row.setAlignmentX(0f);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        return row;
    }

    private static Component gap(int h) {
        return Box.createVerticalStrut(h);
    }

    // ------------------------------------------------------------------ schedule

    private JComponent schedulePanel() {
        JPanel p = column();
        p.add(left(DeskApp.label("Scheduled meetings", Font.BOLD, 22, DeskApp.INK)));
        p.add(left(wrap("Each meeting keeps the same link, so you can send it in advance. "
                + "Kindesk reminds you 10 minutes before while it is open.", 13, DeskApp.MUTED)));
        p.add(gap(10));
        p.add(buttons(btn("+ Schedule a meeting", true, () -> edit(null))));
        p.add(gap(10));
        long now = System.currentTimeMillis();
        List<Object[]> up = planner.upcoming(now);
        if (up.isEmpty()) p.add(left(wrap("Nothing scheduled yet.", 14, DeskApp.MUTED)));
        for (Object[] item : up) {
            Planner.Meeting m = (Planner.Meeting) item[0];
            long start = (Long) item[1];
            boolean live = start <= now;
            JPanel c = card();
            c.add(left(DeskApp.label((live ? "● Now · " : "") + m.title, Font.BOLD, 16,
                    live ? DeskApp.VIOLET : DeskApp.INK)));
            String sub = Planner.when(start) + " · " + m.minutes + " min"
                    + (m.repeat != Planner.REPEAT_NONE ? " · " + Planner.REPEAT_NAMES[m.repeat] : "");
            c.add(left(DeskApp.label(sub, Font.PLAIN, 13, DeskApp.MUTED)));
            c.add(left(DeskApp.label("Code " + m.code, Font.BOLD, 12, DeskApp.VIOLET)));
            if (!m.note.isEmpty()) c.add(left(wrap(m.note, 13, DeskApp.MUTED)));
            c.add(gap(8));
            c.add(buttons(
                    btn("Start", true, () -> start(m, true)),
                    btn("Join", false, () -> start(m, false)),
                    btn("Copy invite", false, () -> {
                        copy(Planner.inviteText(DeskApp.savedServer(), m, start));
                        JOptionPane.showMessageDialog(this, "Invitation copied. Paste it into email, WhatsApp or chat.");
                    }),
                    btn("Edit", false, () -> edit(m))));
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
            p.add(gap(10));
        }
        List<Planner.Meeting> past = planner.past(now);
        if (!past.isEmpty()) {
            p.add(gap(8));
            p.add(left(DeskApp.label("PAST", Font.BOLD, 12, DeskApp.VIOLET)));
            int n = 0;
            for (Planner.Meeting m : past) {
                if (n++ >= 10) break;
                p.add(left(DeskApp.label(m.title + " · " + Planner.when(m.start), Font.PLAIN, 13, DeskApp.MUTED)));
            }
        }
        p.add(Box.createVerticalGlue());
        return p;
    }

    private void start(Planner.Meeting m, boolean host) {
        String name = DeskApp.savedName(System.getProperty("user.name", "Computer"));
        dispose();
        JFrame from = owner != null && owner.isDisplayable() ? owner : null;
        if (host) {
            DeskApp.startHost(from, name, false, true, DeskApp.savedServer(), m.code);
        } else {
            DeskApp.startJoin(from, name, "", m.code, false, DeskApp.savedServer());
        }
    }

    private static void copy(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    private void edit(Planner.Meeting m) {
        boolean isNew = m == null;
        JTextField title = new JTextField(isNew ? "" : m.title, 28);
        Calendar c = Calendar.getInstance();
        if (isNew) {
            c.add(Calendar.HOUR_OF_DAY, 1);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
        } else {
            c.setTimeInMillis(m.start);
        }
        JSpinner when = new JSpinner(new SpinnerDateModel(c.getTime(), null, null, Calendar.MINUTE));
        when.setEditor(new JSpinner.DateEditor(when, "EEE d MMM yyyy, h:mm a"));
        String[] lengthNames = new String[LENGTHS.length];
        int pick = 1;
        for (int i = 0; i < LENGTHS.length; i++) {
            lengthNames[i] = Planner.duration(LENGTHS[i]);
            if (!isNew && LENGTHS[i] == m.minutes) pick = i;
        }
        JComboBox<String> length = new JComboBox<>(lengthNames);
        length.setSelectedIndex(pick);
        JComboBox<String> repeat = new JComboBox<>(Planner.REPEAT_NAMES);
        if (!isNew) repeat.setSelectedIndex(m.repeat);
        JTextArea note = new JTextArea(isNew ? "" : m.note, 3, 28);
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        JCheckBox remind = new JCheckBox("Remind me 10 minutes before", isNew || m.remind);

        JPanel form = new JPanel(new GridLayout(0, 1, 0, 4));
        form.add(new JLabel("Title"));
        form.add(title);
        form.add(new JLabel("Date and time"));
        form.add(when);
        form.add(new JLabel("Length"));
        form.add(length);
        form.add(new JLabel("Repeat"));
        form.add(repeat);
        JPanel all = new JPanel(new BorderLayout(0, 6));
        all.add(form, BorderLayout.NORTH);
        JPanel noteBox = new JPanel(new BorderLayout());
        noteBox.add(new JLabel("Agenda or note (optional)"), BorderLayout.NORTH);
        noteBox.add(new JScrollPane(note), BorderLayout.CENTER);
        noteBox.add(remind, BorderLayout.SOUTH);
        all.add(noteBox, BorderLayout.CENTER);

        Object[] options = isNew ? new Object[]{"Schedule", "Cancel"} : new Object[]{"Save", "Delete", "Cancel"};
        int r = JOptionPane.showOptionDialog(this, all, isNew ? "Schedule a meeting" : "Change meeting",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (r < 0 || "Cancel".equals(options[r])) return;
        if ("Delete".equals(options[r])) {
            if (JOptionPane.showConfirmDialog(this, "Delete \"" + m.title + "\"?", "Kindesk",
                    JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                planner.delete(m);
                changed();
            }
            return;
        }
        long startAt = ((Date) when.getValue()).getTime();
        int minutes = LENGTHS[length.getSelectedIndex()];
        Planner.Meeting target;
        if (isNew) {
            target = planner.schedule(title.getText(), startAt, minutes, repeat.getSelectedIndex(), note.getText());
        } else {
            target = m;
            synchronized (planner) {
                m.title = title.getText();
                m.start = startAt;
                m.minutes = minutes;
                m.repeat = repeat.getSelectedIndex();
                m.note = note.getText();
            }
        }
        synchronized (planner) {
            target.remind = remind.isSelected();
        }
        planner.update(target);
        changed();
        if (isNew) {
            long next = Planner.nextStart(target, System.currentTimeMillis());
            copy(Planner.inviteText(DeskApp.savedServer(), target, next >= 0 ? next : target.start));
            JOptionPane.showMessageDialog(this, "Scheduled. The invitation with the link is copied:\n"
                    + "paste it into email, WhatsApp or chat.", "Kindesk", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    // ------------------------------------------------------------------ history and reports

    private JComponent historyPanel() {
        JPanel p = column();
        p.add(left(DeskApp.label("History & reports", Font.BOLD, 22, DeskApp.INK)));
        p.add(left(wrap("Kept on this computer. Only names, times and counts — never screens, voices or chat text.",
                13, DeskApp.MUTED)));
        p.add(gap(10));
        JPanel sum = card();
        sum.add(left(wrap(planner.summary(30, System.currentTimeMillis()), 14, DeskApp.INK)));
        sum.setMaximumSize(new Dimension(Integer.MAX_VALUE, sum.getPreferredSize().height));
        p.add(sum);
        p.add(gap(10));
        p.add(buttons(btn("Export for Excel (CSV)", false, this::exportCsv), btn("Clear all", false, () -> {
            if (JOptionPane.showConfirmDialog(this, "Delete all meeting history"
                    + (Account.load(DeskApp.dataFolder()) != null ? " here and on your other signed-in devices?" : "?"),
                    "Kindesk", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                planner.clearHistory();
                changed();
            }
        })));
        p.add(gap(10));
        List<Planner.Visit> visits = planner.visits();
        if (visits.isEmpty()) p.add(left(wrap("No meetings yet.", 14, DeskApp.MUTED)));
        int n = 0;
        for (Planner.Visit v : visits) {
            if (n++ >= 100) break;
            JPanel c = card();
            c.add(left(DeskApp.label(v.title, Font.BOLD, 14, DeskApp.INK)));
            c.add(left(DeskApp.label(Planner.when(v.joined) + " · " + Planner.duration(v.minutes()) + " · "
                    + v.attendees.size() + " people" + (v.host ? " · hosted" : ""), Font.PLAIN, 12, DeskApp.MUTED)));
            c.add(gap(6));
            c.add(buttons(btn("Report", false, () -> showReport(v))));
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
            p.add(gap(8));
        }
        p.add(Box.createVerticalGlue());
        return p;
    }

    private void showReport(Planner.Visit v) {
        JTextArea t = new JTextArea(Planner.report(v), 18, 50);
        t.setEditable(false);
        t.setFont(DeskApp.font(Font.PLAIN, 13));
        Object[] options = {"Close", "Copy", "Delete"};
        int r = JOptionPane.showOptionDialog(this, new JScrollPane(t), "Meeting report",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (r == 1) copy(Planner.report(v));
        if (r == 2) {
            planner.deleteVisit(v);
            changed();
        }
    }

    private void exportCsv() {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(System.getProperty("user.home"), "Kindesk meeting history.csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            // A byte-order mark so Excel shows Indian-language names correctly.
            byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
            byte[] data = planner.csv().getBytes(StandardCharsets.UTF_8);
            byte[] all = new byte[bom.length + data.length];
            System.arraycopy(bom, 0, all, 0, bom.length);
            System.arraycopy(data, 0, all, bom.length, data.length);
            Files.write(fc.getSelectedFile().toPath(), all);
            JOptionPane.showMessageDialog(this, "Saved: " + fc.getSelectedFile().getName());
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Could not save: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ account

    private JComponent accountPanel() {
        JPanel p = column();
        File folder = DeskApp.dataFolder();
        Account a = Account.load(folder);
        p.add(left(DeskApp.label("Kindesk account", Font.BOLD, 22, DeskApp.INK)));
        p.add(gap(8));
        if (a != null) {
            JPanel c = card();
            c.add(left(DeskApp.label("Signed in as", Font.PLAIN, 12, DeskApp.MUTED)));
            c.add(left(DeskApp.label(a.email, Font.BOLD, 16, DeskApp.INK)));
            c.add(left(DeskApp.label(a.lastStatus.isEmpty() ? "Not synced yet" : a.lastStatus, Font.PLAIN, 12,
                    DeskApp.MUTED)));
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
            p.add(gap(10));
            p.add(buttons(
                    btn("Sync now", true, () -> background(() -> a.sync(planner))),
                    btn("Sign out of this computer", false, () -> background(() -> {
                        a.signOut();
                        return "Signed out. Your meetings stay on this computer.";
                    })),
                    btn("Delete my account", false, () -> {
                        JPasswordField pw = new JPasswordField(20);
                        int r = JOptionPane.showConfirmDialog(this, new Object[]{
                            "This removes your account and its saved data from the Kindesk server.\n"
                                    + "Meetings and history stay on this computer.\n\nPassword:", pw},
                                "Delete account?", JOptionPane.OK_CANCEL_OPTION);
                        if (r == JOptionPane.OK_OPTION) {
                            String pass = new String(pw.getPassword());
                            background(() -> {
                                a.deleteAccount(pass);
                                return "Account deleted.";
                            });
                        }
                    })));
        } else {
            p.add(left(wrap("Optional. Sign in to keep your scheduled meetings and history the same on your "
                    + "computer and your phone.", 13, DeskApp.MUTED)));
            p.add(gap(12));
            p.add(left(DeskApp.label("Email", Font.BOLD, 12, DeskApp.VIOLET)));
            JTextField email = new JTextField(28);
            email.setMaximumSize(new Dimension(380, 32));
            email.setAlignmentX(0f);
            p.add(email);
            p.add(gap(8));
            p.add(left(DeskApp.label("Password (at least 8 characters)", Font.BOLD, 12, DeskApp.VIOLET)));
            JPasswordField pw = new JPasswordField(28);
            pw.setMaximumSize(new Dimension(380, 32));
            pw.setAlignmentX(0f);
            p.add(pw);
            p.add(gap(12));
            p.add(buttons(
                    btn("Sign in", true, () -> {
                        String e = email.getText();
                        String pass = new String(pw.getPassword());
                        background(() -> "Signed in. "
                                + Account.signIn(DeskApp.savedServer(), e, pass, folder).sync(planner));
                    }),
                    btn("Create account", false, () -> {
                        String e = email.getText();
                        String pass = new String(pw.getPassword());
                        background(() -> "Account created. "
                                + Account.signUp(DeskApp.savedServer(), e, pass, folder).sync(planner));
                    })));
        }
        p.add(gap(18));
        JPanel note = card();
        note.add(left(wrap("How your data is protected:\n"
                + "• Your email and password never leave this computer. The server gets only a one-way number and "
                + "a key made from them.\n"
                + "• Your meetings and history are locked here with your password before upload. The Kindesk "
                + "server cannot read them.\n"
                + "• Because of this, a forgotten password cannot be reset. Your data is still safe on this "
                + "computer; make a new account to sync again.", 12, DeskApp.MUTED)));
        note.setMaximumSize(new Dimension(Integer.MAX_VALUE, note.getPreferredSize().height));
        p.add(note);
        p.add(Box.createVerticalGlue());
        return p;
    }

    interface Job {
        String run() throws IOException;
    }

    private void background(Job job) {
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
        Thread t = new Thread(() -> {
            String msg;
            try {
                msg = job.run();
            } catch (IOException | RuntimeException e) {
                msg = e.getMessage() == null ? "Something went wrong." : e.getMessage();
            }
            String m = msg;
            SwingUtilities.invokeLater(() -> {
                setCursor(java.awt.Cursor.getDefaultCursor());
                JOptionPane.showMessageDialog(this, m, "Kindesk", JOptionPane.INFORMATION_MESSAGE);
                refresh();
            });
        }, "kindesk-account");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ reminders (while Kindesk is open)

    static void startReminders() {
        if (reminderTimer != null) return;
        reminderTimer = new Timer(30_000, e -> checkReminders());
        reminderTimer.setInitialDelay(3_000);
        reminderTimer.start();
    }

    private static void checkReminders() {
        Preferences prefs = Preferences.userNodeForPackage(DeskPlanner.class);
        long now = System.currentTimeMillis();
        long from = Math.max(prefs.getLong("remindedUpTo", now - 15 * 60_000L), now - 15 * 60_000L);
        long to = now + 30_000L;
        List<Object[]> due = Planner.open(DeskApp.dataFolder()).remindersDue(from, to);
        prefs.putLong("remindedUpTo", to);
        for (Object[] d : due) showReminder((Planner.Meeting) d[0], (Long) d[1]);
    }

    private static void showReminder(Planner.Meeting m, long start) {
        Toolkit.getDefaultToolkit().beep();
        long mins = Math.max(0, (start - System.currentTimeMillis() + 30_000L) / 60_000L);
        JOptionPane pane = new JOptionPane(m.title + "\n" + (mins <= 0 ? "Starting now" : "Starts in " + mins
                + " min") + " · " + m.minutes + " min long", JOptionPane.INFORMATION_MESSAGE,
                JOptionPane.DEFAULT_OPTION, null, new Object[]{"Start (host)", "Join", "Later"}, "Start (host)");
        JDialog d = pane.createDialog(null, "Kindesk reminder");
        d.setModal(false);
        d.setAlwaysOnTop(true);
        d.setIconImages(DeskApp.logoIcons());
        pane.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY, ev -> {
            Object v = pane.getValue();
            d.dispose();
            if (!"Start (host)".equals(v) && !"Join".equals(v)) return;
            if (inMeeting()) {
                JOptionPane.showMessageDialog(null, "Leave the current meeting first, then start it from Schedule.");
                return;
            }
            JFrame home = null;
            for (Frame f : Frame.getFrames()) {
                if (f instanceof DeskApp.StartWindow && f.isDisplayable()) home = (JFrame) f;
            }
            String name = DeskApp.savedName(System.getProperty("user.name", "Computer"));
            if ("Join".equals(v)) {
                DeskApp.startJoin(home, name, "", m.code, false, DeskApp.savedServer());
            } else {
                DeskApp.startHost(home, name, false, true, DeskApp.savedServer(), m.code);
            }
        });
        d.setVisible(true);
    }

    private static boolean inMeeting() {
        for (Frame f : Frame.getFrames()) {
            if (f instanceof DeskMeeting && f.isDisplayable()) return true;
        }
        return false;
    }
}
