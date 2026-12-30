package app.kindesk;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

/**
 * Kindesk for Windows, design E ("Family Circle"): sign in / create account / skip, then a home screen
 * with your circle first, quick actions and "I need help on this PC".
 */
final class DeskHome extends JFrame {

    private static final Color VIOLET = DeskApp.VIOLET;
    private static final Color INK = DeskApp.INK;
    private static final Color PAPER = DeskApp.PAPER;
    private static final Color MUTED = DeskApp.MUTED;
    private static final Color SOFT = DeskApp.SOFT;
    private static final Color TEAL = DeskApp.TEAL;
    private static final Color WHITE = Color.WHITE;
    private static final Color LINE = new Color(0xE4E1F2);
    private static final Color PALE = new Color(0xE2D6FB);
    private static final int[][] COLORS = {
            {0xFFB36B, 0x3B1E00}, {0x7FE7DC, 0x053A35}, {0xFFE08A, 0x3A2C00},
            {0xB9C8FF, 0x0E2266}, {0xFFB3C7, 0x4A0B1E}, {0xC6F0A0, 0x1F3A05},
    };

    private final String defaultName;
    private boolean signUp;
    private String selected;

    DeskHome(String defaultName) {
        super("Kindesk");
        this.defaultName = defaultName;
        setIconImages(DeskApp.logoIcons());
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1180, 760);
        setMinimumSize(new Dimension(980, 680));
        setLocationRelativeTo(null);
        if (Account.load(DeskApp.dataFolder()) == null && !prefs().getBoolean("guest", false)) showAuth();
        else showHome();
    }

    private static Preferences prefs() {
        return Preferences.userNodeForPackage(DeskApp.class);
    }

    private String name() {
        return DeskApp.savedName(defaultName).trim();
    }

    // =================================================================== saved circle (same format as the phone)

    static final class Person {
        String name;
        String code;
        int color;
    }

    static List<Person> loadCircle() {
        List<Person> out = new ArrayList<>();
        String raw = prefs().get("circle", "");
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] f = line.split("\t");
            if (f.length < 3 || Room.findCode(f[1]) == null) continue;
            Person p = new Person();
            p.name = f[0];
            p.code = f[1];
            try {
                p.color = Integer.parseInt(f[2]);
            } catch (NumberFormatException e) {
                p.color = 0;
            }
            out.add(p);
        }
        return out;
    }

    static void saveCircle(List<Person> all) {
        StringBuilder sb = new StringBuilder();
        for (Person p : all) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(clean(p.name)).append('\t').append(p.code).append('\t').append(p.color).append("\t0");
        }
        prefs().put("circle", sb.toString());
    }

    private static String clean(String s) {
        String t = s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').trim();
        return t.length() > 30 ? t.substring(0, 30) : t;
    }

    // =================================================================== sign in

    private void showAuth() {
        JPanel root = new JPanel(new GridLayout(1, 2));
        root.setBackground(PAPER);

        JComponent art = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = smooth(g0);
                g.setColor(VIOLET);
                g.fillRect(0, 0, getWidth(), getHeight());
                int cx = getWidth() / 2;
                int cy = getHeight() / 2 + 10;
                g.setColor(new Color(255, 255, 255, 56));
                g.setStroke(new BasicStroke(1.6f));
                g.draw(new Ellipse2D.Float(cx - 170, cy - 170, 340, 340));
                g.draw(new Ellipse2D.Float(cx - 100, cy - 100, 200, 200));
                dot(g, cx, cy, 52, WHITE, VIOLET, "You", null, 22);
                String[] n = {"Papa", "Mummy", "Didi"};
                List<Person> c = loadCircle();
                for (int i = 0; i < Math.min(3, c.size()); i++) n[i] = c.get(i).name;
                int[][] at = {{-150, -75}, {140, -65}, {110, 115}};
                int[] r = {38, 36, 32};
                for (int i = 0; i < 3; i++) {
                    dot(g, cx + at[i][0], cy + at[i][1], r[i], new Color(COLORS[i][0]), new Color(COLORS[i][1]),
                            initial(n[i]), n[i], 24);
                }
                g.setColor(new Color(255, 255, 255, 180));
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{6, 5}, 0));
                g.draw(new Ellipse2D.Float(cx - 150, cy + 95, 58, 58));
                g.setFont(DeskApp.font(Font.PLAIN, 28));
                center(g, "+", cx - 121, cy + 134);
                g.setColor(WHITE);
                g.fill(new RoundRectangle2D.Float(32, 28, 48, 48, 22, 22));
                Graphics2D lg = (Graphics2D) g.create();
                lg.translate(36, 32);
                DeskApp.paintLogo(lg, 40);
                lg.dispose();
                g.setColor(WHITE);
                g.setFont(DeskApp.font(Font.BOLD, 22));
                g.drawString("Kindesk", 88, 60);
                g.setFont(DeskApp.font(Font.BOLD, 30));
                center(g, "Be there, from anywhere.", cx, getHeight() - 70);
                g.dispose();
            }
        };
        root.add(art);

        JPanel form = new JPanel();
        form.setBackground(PAPER);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(new EmptyBorder(80, 70, 40, 70));
        form.add(left(DeskApp.label(signUp ? "Create your free account" : "Welcome to Kindesk", Font.BOLD, 30, INK)));
        form.add(Box.createVerticalStrut(6));
        form.add(left(DeskApp.label(signUp ? "Keeps your circle and meetings the same on every device."
                : "Help family, meet with a link, on any network.", Font.PLAIN, 15, MUTED)));
        form.add(Box.createVerticalStrut(28));
        JTextField nameF = null;
        if (signUp) {
            form.add(left(DeskApp.label("Your name", Font.BOLD, 13, MUTED)));
            nameF = DeskApp.field("Your name");
            nameF.setText(DeskApp.savedName(defaultName));
            nameF.setAlignmentX(0f);
            form.add(nameF);
            form.add(Box.createVerticalStrut(14));
        }
        form.add(left(DeskApp.label("Email", Font.BOLD, 13, MUTED)));
        JTextField email = DeskApp.field("Email");
        email.setAlignmentX(0f);
        form.add(email);
        form.add(Box.createVerticalStrut(14));
        form.add(left(DeskApp.label(signUp ? "Password (at least 8 characters)" : "Password", Font.BOLD, 13, MUTED)));
        JPasswordField pw = new JPasswordField();
        pw.setFont(DeskApp.font(Font.PLAIN, 15));
        pw.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0xD8D4EC), 1, true),
                new EmptyBorder(8, 10, 8, 10)));
        pw.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        pw.setAlignmentX(0f);
        form.add(pw);
        JLabel error = DeskApp.label(" ", Font.PLAIN, 13, DeskApp.RED);
        form.add(Box.createVerticalStrut(8));
        form.add(left(error));
        form.add(Box.createVerticalStrut(10));

        JButton go = wide(DeskApp.button(signUp ? "Create account" : "Sign in", VIOLET, WHITE), 48);
        final JTextField fName = nameF;
        Runnable submit = () -> submit(fName, email, pw, go, error);
        go.addActionListener(e -> submit.run());
        pw.addActionListener(e -> submit.run());
        form.add(go);
        form.add(Box.createVerticalStrut(10));
        JButton other = wide(DeskApp.button(signUp ? "I already have an account" : "Create a free account", SOFT,
                VIOLET), 46);
        other.addActionListener(e -> {
            signUp = !signUp;
            showAuth();
        });
        form.add(other);
        form.add(Box.createVerticalStrut(18));
        JButton skip = DeskApp.button("Skip for now", PAPER, VIOLET);
        skip.setAlignmentX(0f);
        skip.addActionListener(e -> {
            prefs().putBoolean("guest", true);
            showHome();
        });
        form.add(skip);
        form.add(Box.createVerticalGlue());
        form.add(left(new JLabel("<html><div style='width:360px;color:#4B4766'>Your password never "
                + "leaves this computer. Nobody can control it unless you click Allow.</div></html>")));
        root.add(form);
        setContentPane(root);
        revalidate();
        repaint();
    }

    private void submit(JTextField nameF, JTextField email, JPasswordField pw, JButton go, JLabel error) {
        String n = nameF == null ? "" : nameF.getText().trim();
        String e = email.getText().trim();
        String p = new String(pw.getPassword());
        if (nameF != null && n.isEmpty()) {
            error.setText("Type your name.");
            return;
        }
        if (!Account.looksLikeEmail(e)) {
            error.setText("Type a valid email address.");
            return;
        }
        if (p.length() < Account.MIN_PASSWORD) {
            error.setText("The password needs at least 8 characters.");
            return;
        }
        error.setText(" ");
        go.setEnabled(false);
        go.setText("Please wait…");
        boolean up = signUp;
        Thread t = new Thread(() -> {
            String msg = null;
            try {
                Account a = up ? Account.signUp(DeskApp.savedServer(), e, p, DeskApp.dataFolder())
                        : Account.signIn(DeskApp.savedServer(), e, p, DeskApp.dataFolder());
                try {
                    a.sync(Planner.open(DeskApp.dataFolder()));
                } catch (IOException | RuntimeException ignored) {
                    // Sync can happen later.
                }
            } catch (IOException | RuntimeException ex) {
                msg = ex.getMessage() == null ? "Something went wrong. Check the internet and try again." : ex.getMessage();
            }
            String m = msg;
            SwingUtilities.invokeLater(() -> {
                if (m != null) {
                    go.setEnabled(true);
                    go.setText(up ? "Create account" : "Sign in");
                    error.setText(m);
                    return;
                }
                if (up) DeskApp.saveName(n);
                prefs().putBoolean("guest", false);
                showHome();
            });
        }, "kindesk-signin");
        t.setDaemon(true);
        t.start();
    }

    // =================================================================== home

    private void showHome() {
        List<Person> circle = loadCircle();
        Person sel = null;
        for (Person p : circle) if (p.code.equals(selected)) sel = p;
        if (sel == null && !circle.isEmpty()) sel = circle.get(0);
        if (sel != null) selected = sel.code;

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(PAPER);

        // Left menu
        JPanel side = new JPanel();
        side.setBackground(WHITE);
        side.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, LINE),
                new EmptyBorder(24, 16, 20, 16)));
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setPreferredSize(new Dimension(230, 10));
        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        brand.setOpaque(false);
        brand.add(new DeskApp.Logo(34));
        brand.add(DeskApp.label("Kindesk", Font.BOLD, 20, INK));
        brand.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        brand.setAlignmentX(0f);
        side.add(brand);
        side.add(Box.createVerticalStrut(22));
        side.add(menu("Home", true, this::showHome));
        side.add(menu("My circle", false, this::manageCircle));
        side.add(menu("Meetings", false, this::newMeeting));
        side.add(menu("Schedule", false, () -> DeskPlanner.open(this)));
        side.add(menu("Kindesk Fleet", false, this::fleet));
        side.add(menu("AI tools", false, () -> DeskAi.tools(this)));
        side.add(menu(DeskPc.mac() ? "Mac check" : "PC check", false, () -> DeskPc.showCheck(this)));
        side.add(menu("Settings", false, this::settings));
        side.add(Box.createVerticalGlue());
        JComponent me = profileChip();
        side.add(me);
        side.add(Box.createVerticalStrut(12));
        JButton help = wide(DeskApp.button("I need help on this PC", TEAL, new Color(0x06302C)), 46);
        help.addActionListener(e -> askForHelp());
        side.add(help);
        root.add(side, BorderLayout.WEST);

        // Main area
        JPanel main = new JPanel();
        main.setOpaque(false);
        main.setLayout(new BoxLayout(main, BoxLayout.Y_AXIS));
        main.setBorder(new EmptyBorder(24, 30, 24, 30));

        Round hero = new Round(VIOLET, 28);
        hero.setLayout(new BorderLayout(24, 0));
        hero.setBorder(new EmptyBorder(24, 28, 24, 24));
        hero.setMaximumSize(new Dimension(Integer.MAX_VALUE, 280));
        JPanel heroLeft = new JPanel();
        heroLeft.setOpaque(false);
        heroLeft.setLayout(new BoxLayout(heroLeft, BoxLayout.Y_AXIS));
        heroLeft.add(left(DeskApp.label(greeting(), Font.PLAIN, 14, PALE)));
        heroLeft.add(left(DeskApp.label(name().isEmpty() ? "Welcome" : name(), Font.BOLD, 28, WHITE)));
        heroLeft.add(Box.createVerticalStrut(20));
        heroLeft.add(left(DeskApp.label("YOUR CIRCLE", Font.BOLD, 13, PALE)));
        heroLeft.add(Box.createVerticalStrut(10));
        JPanel people = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        people.setOpaque(false);
        for (Person p : circle) {
            people.add(new Avatar(p.name, new Color(COLORS[Math.floorMod(p.color, COLORS.length)][0]),
                    new Color(COLORS[Math.floorMod(p.color, COLORS.length)][1]), p.code.equals(selected), () -> {
                        selected = p.code;
                        showHome();
                    }));
        }
        people.add(new Avatar("Add", new Color(255, 255, 255, 40), WHITE, false, this::askAdd));
        heroLeft.add(left(people));
        hero.add(heroLeft, BorderLayout.CENTER);

        Round card = new Round(WHITE, 22);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(20, 20, 20, 20));
        card.setPreferredSize(new Dimension(340, 220));
        if (sel != null) {
            final Person who = sel;
            card.add(left(DeskApp.label(who.name, Font.BOLD, 20, INK)));
            card.add(left(DeskApp.label("In your circle", Font.BOLD, 13, new Color(0x7E3BED))));
            card.add(Box.createVerticalStrut(16));
            JButton h = wide(DeskApp.button("Help " + who.name, VIOLET, WHITE), 46);
            h.addActionListener(e -> helpPerson(who));
            card.add(h);
            card.add(Box.createVerticalStrut(8));
            JPanel two = new JPanel(new GridLayout(1, 2, 8, 0));
            two.setOpaque(false);
            JButton call = DeskApp.button("Video call", SOFT, VIOLET);
            call.addActionListener(e -> newMeeting());
            JButton code = DeskApp.button("Send code", SOFT, VIOLET);
            code.addActionListener(e -> showInvite(who));
            two.add(call);
            two.add(code);
            two.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
            two.setAlignmentX(0f);
            card.add(two);
            card.add(Box.createVerticalGlue());
            card.add(left(DeskApp.label(who.name + " clicks Allow first and can stop anytime.", Font.PLAIN, 12, MUTED)));
        } else {
            card.add(left(DeskApp.label("Add your family", Font.BOLD, 20, INK)));
            card.add(Box.createVerticalStrut(6));
            card.add(left(new JLabel("<html><div style='width:260px;color:#4B4766'>Save Papa, Mummy or anyone you "
                    + "help. Next time, just click their name instead of typing a code.</div></html>")));
            card.add(Box.createVerticalStrut(14));
            JButton add = wide(DeskApp.button("Add someone", VIOLET, WHITE), 46);
            add.addActionListener(e -> askAdd());
            card.add(add);
        }
        hero.add(card, BorderLayout.EAST);
        hero.setAlignmentX(0f);
        main.add(hero);
        main.add(Box.createVerticalStrut(20));

        JPanel tiles = new JPanel(new GridLayout(1, 3, 16, 0));
        tiles.setOpaque(false);
        tiles.setMaximumSize(new Dimension(Integer.MAX_VALUE, 130));
        tiles.setAlignmentX(0f);
        tiles.add(tile("New meeting", "Up to 300 people", new Color(0xECE4FC), VIOLET, this::newMeeting));
        tiles.add(tile("Share & See", "Show your screen, or see someone's with a code", new Color(0xFCEBD9),
                new Color(0xB85F06), this::shareAndSee, "Share this PC"));
        tiles.add(tile("Schedule", "Plan a meeting, get reminders", new Color(0xF1EBFE), new Color(0x7E3BED),
                () -> DeskPlanner.open(this)));
        main.add(tiles);
        main.add(Box.createVerticalStrut(20));

        Round safe = new Round(new Color(0xF4F0FF), 20);
        safe.setLayout(new BorderLayout());
        safe.setBorder(new EmptyBorder(16, 20, 16, 20));
        safe.add(new JLabel("<html><b style='color:#5B21B6'>✓ Safe by design.</b> <span style='color:#4B4766'>"
                + "Nothing happens until the other person clicks Allow. Banking and UPI screens stay hidden. "
                + "Your circle's codes stay only on your devices.</span></html>"));
        safe.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        safe.setAlignmentX(0f);
        main.add(safe);
        main.add(Box.createVerticalGlue());

        root.add(main, BorderLayout.CENTER);
        setContentPane(root);
        revalidate();
        repaint();
    }

    private static String greeting() {
        int h = java.time.LocalTime.now().getHour();
        return h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening";
    }

    // ------------------------------------------------------------------ actions

    private void newMeeting() {
        DeskApp.startHost(this, name().isEmpty() ? defaultName : name(), false, true, DeskApp.savedServer());
    }

    /** Kindesk Fleet: run one (control many phones and PCs) or join one as a device. */
    private void fleet() {
        String me = name().isEmpty() ? defaultName : name();
        Object[] opts = {"Start a Fleet (control many)", "Join a Fleet with a code", "Cancel"};
        int r = JOptionPane.showOptionDialog(this,
                "Kindesk Fleet lets one person see and control many phones and computers together, for a class,\n"
                        + "a lab or an office. Each device joins with the code and clicks Allow. A red Stop bar shows on\n"
                        + "every device being controlled.",
                "Kindesk Fleet", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, opts, opts[0]);
        if (r == 0) {
            DeskApp.startFleet(this, me, DeskApp.savedServer());
        } else if (r == 1) {
            String code = JOptionPane.showInputDialog(this, "Fleet code (from the person running the Fleet):");
            if (code == null || code.trim().isEmpty()) return;
            DeskApp.startJoin(this, me, "", code.trim().toUpperCase(), true, DeskApp.savedServer());
        }
    }

    private void helpPerson(Person p) {
        int r = JOptionPane.showOptionDialog(this,
                "Ask " + p.name + " to open Kindesk, tap \"I need help\" and choose you.\n"
                        + "Then click Connect. " + p.name + " will tap Allow before you can control the screen.",
                "Help " + p.name, JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null,
                new Object[]{"Connect", "Not now"}, "Connect");
        if (r == 0) DeskApp.startJoin(this, name().isEmpty() ? defaultName : name(), "", p.code, false,
                DeskApp.savedServer());
    }

    private void askForHelp() {
        List<Person> circle = loadCircle();
        String me = name().isEmpty() ? defaultName : name();
        if (circle.isEmpty()) {
            DeskApp.startHost(this, me, true, true, DeskApp.savedServer());
            return;
        }
        Object[] options = new Object[circle.size() + 1];
        for (int i = 0; i < circle.size(); i++) options[i] = circle.get(i).name;
        options[circle.size()] = "Someone else (show a code)";
        Object pick = JOptionPane.showInputDialog(this, "Who should help you?", "I need help",
                JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
        if (pick == null) return;
        for (Person p : circle) {
            if (p.name.equals(pick)) {
                DeskApp.startHost(this, me, true, true, DeskApp.savedServer(), p.code);
                return;
            }
        }
        DeskApp.startHost(this, me, true, true, DeskApp.savedServer());
    }

    private void askAdd() {
        String n = JOptionPane.showInputDialog(this, "Name (e.g. Papa):", "Add to your circle", JOptionPane.PLAIN_MESSAGE);
        if (n == null || clean(n).isEmpty()) return;
        int r = JOptionPane.showOptionDialog(this,
                "You will both keep one private code.\nCreate a new code and send it to " + clean(n)
                        + ", or type the code they sent you.",
                "Add " + clean(n), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                new Object[]{"Create a code", "I have a code", "Cancel"}, "Create a code");
        String code;
        if (r == 0) {
            code = SecureChannel.newCode();
        } else if (r == 1) {
            String c = JOptionPane.showInputDialog(this, "Code " + clean(n) + " sent you:", "I have a code",
                    JOptionPane.PLAIN_MESSAGE);
            code = c == null ? null : Room.findCode(c);
            if (code == null) {
                if (c != null) JOptionPane.showMessageDialog(this, "That code doesn't look right.");
                return;
            }
        } else {
            return;
        }
        List<Person> all = loadCircle();
        Person p = new Person();
        p.name = clean(n);
        p.code = code;
        p.color = all.size();
        all.add(p);
        saveCircle(all);
        selected = p.code;
        showHome();
        if (r == 0) showInvite(p);
    }

    private void showInvite(Person p) {
        String me = name().isEmpty() ? "I" : name();
        String text = me + " added you to their Kindesk circle.\n\n"
                + "1. Install Kindesk: https://kindesk.onrender.com/get\n"
                + "2. Open Kindesk, tap + Add in Your circle, choose \"I have a code\" and type: " + p.code + "\n\n"
                + "Keep this code private. Even with it, nobody can control your phone unless you tap Allow.";
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(text), null);
        } catch (Exception ignored) {
            // Clipboard not available.
        }
        JOptionPane.showMessageDialog(this, "Copied! Paste this into WhatsApp or SMS for " + p.name + ":\n\n" + text,
                "Send code", JOptionPane.INFORMATION_MESSAGE);
    }

    private void manageCircle() {
        List<Person> all = loadCircle();
        if (all.isEmpty()) {
            askAdd();
            return;
        }
        Object[] names = new Object[all.size()];
        for (int i = 0; i < all.size(); i++) names[i] = all.get(i).name;
        Object pick = JOptionPane.showInputDialog(this, "Choose someone:", "My circle", JOptionPane.PLAIN_MESSAGE,
                null, names, names[0]);
        if (pick == null) return;
        Person who = null;
        for (Person p : all) if (p.name.equals(pick)) who = p;
        if (who == null) return;
        int r = JOptionPane.showOptionDialog(this, who.name, "My circle", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, new Object[]{"Help", "Send code", "Rename", "Remove", "Close"}, "Help");
        if (r == 0) helpPerson(who);
        else if (r == 1) showInvite(who);
        else if (r == 2) {
            String n = JOptionPane.showInputDialog(this, "New name:", who.name);
            if (n != null && !clean(n).isEmpty()) {
                who.name = clean(n);
                saveCircle(all);
                showHome();
            }
        } else if (r == 3) {
            if (JOptionPane.showConfirmDialog(this, "Remove " + who.name + " and their private code from this computer?",
                    "Remove", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                all.remove(who);
                saveCircle(all);
                showHome();
            }
        }
    }

    private void settings() {
        Account acc = Account.load(DeskApp.dataFolder());
        int r = JOptionPane.showOptionDialog(this,
                (acc != null ? "Signed in as " + acc.email : "Not signed in") + "\nName: " + name(),
                "Settings", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null,
                new Object[]{"Change my name", "Profile picture", acc != null ? "Sign out" : "Sign in", "Server",
                        "Close"}, "Close");
        if (r == 0) {
            String n = JOptionPane.showInputDialog(this, "Your name:", name());
            if (n != null) {
                DeskApp.saveName(n);
                showHome();
            }
        } else if (r == 1) {
            choosePicture();
        } else if (r == 2) {
            if (acc != null) {
                Thread t = new Thread(() -> {
                    acc.signOut();
                    SwingUtilities.invokeLater(() -> {
                        prefs().putBoolean("guest", false);
                        signUp = false;
                        showAuth();
                    });
                });
                t.setDaemon(true);
                t.start();
            } else {
                prefs().putBoolean("guest", false);
                signUp = false;
                showAuth();
            }
        } else if (r == 3) {
            String v = (String) JOptionPane.showInputDialog(this,
                    "Kindesk server (only change this if you run your own server):",
                    "Settings", JOptionPane.PLAIN_MESSAGE, null, null, DeskApp.savedServer());
            if (v != null) DeskApp.saveServer(v.trim().equals(Room.DEFAULT_SERVER) ? "" : v);
        }
    }

    // ------------------------------------------------------------------ profile picture (kept only on this computer)

    private static java.io.File pictureFile() {
        return new java.io.File(DeskApp.dataFolder(), "profile.png");
    }

    private static java.awt.image.BufferedImage picture() {
        try {
            java.io.File f = pictureFile();
            return f.exists() ? javax.imageio.ImageIO.read(f) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void choosePicture() {
        boolean has = pictureFile().exists();
        int r = JOptionPane.showOptionDialog(this, "Your picture is shown only on this computer.", "Profile picture",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null,
                has ? new Object[]{"Choose a picture", "Remove picture", "Close"} : new Object[]{"Choose a picture", "Close"},
                "Choose a picture");
        if (r == 0) {
            javax.swing.JFileChooser fc = new javax.swing.JFileChooser();
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Pictures", "jpg", "jpeg", "png", "gif",
                    "bmp"));
            if (fc.showOpenDialog(this) != javax.swing.JFileChooser.APPROVE_OPTION) return;
            try {
                java.awt.image.BufferedImage src = javax.imageio.ImageIO.read(fc.getSelectedFile());
                if (src == null) throw new IOException("not a picture");
                int side = Math.min(src.getWidth(), src.getHeight());
                java.awt.image.BufferedImage sq = src.getSubimage((src.getWidth() - side) / 2,
                        (src.getHeight() - side) / 2, side, side);
                java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(256, 256,
                        java.awt.image.BufferedImage.TYPE_INT_RGB);
                Graphics2D g = out.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(sq, 0, 0, 256, 256, null);
                g.dispose();
                javax.imageio.ImageIO.write(out, "png", pictureFile());
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "Could not use that picture.");
            }
            showHome();
        } else if (r == 1 && has) {
            //noinspection ResultOfMethodCallIgnored
            pictureFile().delete();
            showHome();
        }
    }

    private JComponent profileChip() {
        java.awt.image.BufferedImage pic = picture();
        String n = name().isEmpty() ? defaultName : name();
        Round chip = new Round(PAPER, 16);
        chip.setLayout(new BorderLayout(10, 0));
        chip.setBorder(new EmptyBorder(10, 10, 10, 10));
        JComponent av = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = smooth(g0);
                Ellipse2D.Float c = new Ellipse2D.Float(0, 0, 38, 38);
                if (pic != null) {
                    g.setClip(c);
                    g.drawImage(pic, 0, 0, 38, 38, null);
                } else {
                    g.setColor(VIOLET);
                    g.fill(c);
                    g.setColor(WHITE);
                    g.setFont(DeskApp.font(Font.BOLD, 17));
                    center(g, initial(n), 19, 25);
                }
                g.dispose();
            }
        };
        av.setPreferredSize(new Dimension(38, 38));
        chip.add(av, BorderLayout.WEST);
        JPanel t = new JPanel(new GridLayout(2, 1));
        t.setOpaque(false);
        t.add(DeskApp.label(n, Font.BOLD, 14, INK));
        Account acc = Account.load(DeskApp.dataFolder());
        t.add(DeskApp.label(acc != null ? "Signed in" : "Profile", Font.PLAIN, 12, MUTED));
        chip.add(t, BorderLayout.CENTER);
        chip.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));
        chip.setAlignmentX(0f);
        clickable(chip, this::settings);
        return chip;
    }

    // ------------------------------------------------------------------ building blocks

    private JComponent tile(String title, String sub, Color tint, Color fg, Runnable click) {
        return tile(title, sub, tint, fg, click, title);
    }

    private JComponent tile(String title, String sub, Color tint, Color fg, Runnable click, String kind) {
        Round t = new Round(WHITE, 20);
        t.setStroke(LINE);
        t.setLayout(new BoxLayout(t, BoxLayout.Y_AXIS));
        t.setBorder(new EmptyBorder(18, 18, 18, 18));
        JComponent icon = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = smooth(g0);
                g.setColor(tint);
                g.fill(new RoundRectangle2D.Float(0, 0, 44, 44, 26, 26));
                g.setColor(fg);
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.translate(10, 10);
                if (kind.startsWith("New")) {
                    g.draw(new RoundRectangle2D.Float(1, 6, 15, 12, 4, 4));
                    java.awt.geom.Path2D t = new java.awt.geom.Path2D.Float();
                    t.moveTo(16, 10.5); t.lineTo(23, 7); t.lineTo(23, 17); t.lineTo(16, 13.5);
                    g.draw(t);
                } else if (kind.startsWith("Share")) {
                    g.draw(new RoundRectangle2D.Float(1, 2, 22, 14, 3, 3));
                    g.drawLine(8, 21, 16, 21);
                    g.drawLine(12, 16, 12, 21);
                    g.drawLine(12, 13, 12, 6);
                    g.drawLine(9, 9, 12, 6);
                    g.drawLine(15, 9, 12, 6);
                } else {
                    g.draw(new RoundRectangle2D.Float(2, 4, 20, 18, 4, 4));
                    g.drawLine(2, 10, 22, 10);
                    g.drawLine(8, 1, 8, 6);
                    g.drawLine(16, 1, 16, 6);
                }
                g.dispose();
            }
        };
        icon.setPreferredSize(new Dimension(44, 44));
        icon.setMaximumSize(new Dimension(44, 44));
        icon.setAlignmentX(0f);
        t.add(icon);
        t.add(Box.createVerticalStrut(12));
        t.add(left(DeskApp.label(title, Font.BOLD, 16, INK)));
        t.add(left(DeskApp.label(sub, Font.PLAIN, 12, MUTED)));
        clickable(t, click);
        return t;
    }

    /** One place for both sides of a screen share: show mine, or see someone's with their code. */
    private void shareAndSee() {
        String[] options = {"Show my screen", "See a screen (enter code)", "Cancel"};
        int pick = JOptionPane.showOptionDialog(this,
                "<html><body style='width:340px'><b>Show my screen</b>: Kindesk gives you a code. Send it, and others "
                        + "see your screen.<br><br><b>See a screen</b>: type the code someone sent you to see their screen "
                        + "or join their meeting.</body></html>",
                "Share & See", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (pick == 0) {
            DeskApp.startHost(this, name().isEmpty() ? defaultName : name(), true, true, DeskApp.savedServer());
        } else if (pick == 1) {
            String text = JOptionPane.showInputDialog(this, "Paste the link or type the code:", "See a screen",
                    JOptionPane.PLAIN_MESSAGE);
            if (text == null || text.trim().isEmpty()) return;
            String c = Room.findCode(text);
            if (c == null) {
                JOptionPane.showMessageDialog(this, "Paste the invite link or type the 10-character code.");
                return;
            }
            String s = Room.findServer(text);
            if (s != null) DeskApp.saveServer(s);
            DeskApp.startJoin(this, name().isEmpty() ? defaultName : name(), "", c, false, DeskApp.savedServer());
        }
    }

    private JComponent joinTile() {
        Round t = new Round(WHITE, 20);
        t.setStroke(LINE);
        t.setLayout(new BoxLayout(t, BoxLayout.Y_AXIS));
        t.setBorder(new EmptyBorder(18, 18, 18, 18));
        t.add(left(DeskApp.label("Join with a code", Font.BOLD, 16, INK)));
        t.add(Box.createVerticalStrut(12));
        JTextField code = DeskApp.field("Code or link");
        JButton go = DeskApp.button("Join", new Color(0x2F6FDB), WHITE);
        Runnable join = () -> {
            String text = code.getText();
            String c = Room.findCode(text);
            if (c == null) {
                JOptionPane.showMessageDialog(this, "Paste the invite link or type the 10-character code.");
                return;
            }
            String s = Room.findServer(text);
            if (s != null) DeskApp.saveServer(s);
            DeskApp.startJoin(this, name().isEmpty() ? defaultName : name(), "", c, false, DeskApp.savedServer());
        };
        go.addActionListener(e -> join.run());
        code.addActionListener(e -> join.run());
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.add(code, BorderLayout.CENTER);
        row.add(go, BorderLayout.EAST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        row.setAlignmentX(0f);
        t.add(row);
        return t;
    }

    private JComponent menu(String text, boolean on, Runnable click) {
        Round m = new Round(on ? new Color(0xECE4FC) : WHITE, 14);
        m.setLayout(new BorderLayout());
        m.setBorder(new EmptyBorder(10, 14, 10, 14));
        m.add(DeskApp.label(text, on ? Font.BOLD : Font.PLAIN, 15, on ? VIOLET : MUTED));
        m.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        m.setAlignmentX(0f);
        clickable(m, click);
        return m;
    }

    private static void clickable(JComponent c, Runnable click) {
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                click.run();
            }
        });
    }

    private static JButton wide(JButton b, int h) {
        b.setMaximumSize(new Dimension(Integer.MAX_VALUE, h));
        b.setAlignmentX(0f);
        return b;
    }

    private static JComponent left(JComponent c) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(c, BorderLayout.WEST);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height + 2));
        p.setAlignmentX(0f);
        return p;
    }

    private static Graphics2D smooth(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }

    private static String initial(String n) {
        String t = n == null ? "" : n.trim();
        return t.isEmpty() ? "?" : t.substring(0, t.offsetByCodePoints(0, 1)).toUpperCase();
    }

    private static void center(Graphics2D g, String s, int x, int baseline) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(s, x - fm.stringWidth(s) / 2, baseline);
    }

    private static void dot(Graphics2D g, int x, int y, int r, Color bg, Color fg, String letter, String label, int size) {
        if (label != null) {
            g.setColor(WHITE);
            g.fill(new Ellipse2D.Float(x - r - 3, y - r - 3, 2 * r + 6, 2 * r + 6));
        }
        g.setColor(bg);
        g.fill(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r));
        g.setColor(fg);
        g.setFont(DeskApp.font(Font.BOLD, size));
        center(g, letter, x, y + size / 3);
        if (label != null) {
            g.setColor(WHITE);
            g.setFont(DeskApp.font(Font.BOLD, 14));
            center(g, label, x, y + r + 22);
        }
    }

    /** A rounded panel. */
    static class Round extends JPanel {
        private final Color fill;
        private final int radius;
        private Color stroke;

        Round(Color fill, int radius) {
            this.fill = fill;
            this.radius = radius;
            setOpaque(false);
        }

        void setStroke(Color c) {
            stroke = c;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            g.setColor(fill);
            g.fill(new RoundRectangle2D.Float(0, 0, getWidth() - 1, getHeight() - 1, radius * 2, radius * 2));
            if (stroke != null) {
                g.setColor(stroke);
                g.draw(new RoundRectangle2D.Float(0, 0, getWidth() - 1, getHeight() - 1, radius * 2, radius * 2));
            }
            g.dispose();
            super.paintComponent(g0);
        }
    }

    /** A person in the circle: a coloured circle with their first letter and name under it. */
    private static final class Avatar extends JComponent {
        Avatar(String name, Color bg, Color fg, boolean on, Runnable click) {
            setPreferredSize(new Dimension(80, 100));
            setToolTipText(name);
            clickable(this, click);
            this.name = name;
            this.bg = bg;
            this.fg = fg;
            this.on = on;
        }

        private final String name;
        private final Color bg;
        private final Color fg;
        private final boolean on;

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            int cx = getWidth() / 2;
            if (on) {
                g.setColor(WHITE);
                g.fill(new Ellipse2D.Float(cx - 38, 2, 76, 76));
                g.setColor(VIOLET);
                g.fill(new Ellipse2D.Float(cx - 35, 5, 70, 70));
            }
            boolean add = "Add".equals(name) && fg.equals(WHITE) && bg.getAlpha() < 255;
            if (add) {
                g.setColor(new Color(255, 255, 255, 180));
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{6, 5}, 0));
                g.draw(new Ellipse2D.Float(cx - 31, 9, 62, 62));
                g.setColor(WHITE);
                g.setFont(DeskApp.font(Font.PLAIN, 30));
                center(g, "+", cx, 51);
            } else {
                g.setColor(bg);
                g.fill(new Ellipse2D.Float(cx - 31, 9, 62, 62));
                g.setColor(fg);
                g.setFont(DeskApp.font(Font.BOLD, 24));
                center(g, initial(name), cx, 49);
            }
            g.setColor(WHITE);
            g.setFont(DeskApp.font(on ? Font.BOLD : Font.PLAIN, 13));
            String n = name.length() > 11 ? name.substring(0, 10) + "…" : name;
            center(g, n, cx, 94);
            g.dispose();
        }
    }
}
