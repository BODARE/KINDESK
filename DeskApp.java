package app.kindesk;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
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
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;

/**
 * Kindesk for Windows: start screen. Host a meeting or join one.
 *
 * Test/automation arguments (optional):
 *   --name "Lab PC"  --host  [--share]
 *   --name "Lab PC"  --join 192.168.1.5 K7PQM-4XWRT  [--share]
 */
public final class DeskApp {

    static final Color VIOLET = new Color(0x7E3BED);
    static final Color TEAL = new Color(0xC6FF34); // lime accent, dark text on it, never on white
    static final Color INK = new Color(0x14112E);
    static final Color INK_2 = new Color(0x1D1942);
    static final Color PAPER = new Color(0xFFFFFF);
    static final Color SOFT = new Color(0xECEAF6);
    static final Color MUTED = new Color(0x4B4766);
    static final Color RED = new Color(0xD93A3A);


    private DeskApp() {
    }

    /**
     * Tells the server this Windows app was opened, for the owner's install counts: a random id kept on this
     * computer, the app version and the Windows version. No name, email or files.
     */
    static void countInstall(String server) {
        Thread t = new Thread(() -> {
            try {
                Preferences p = Preferences.userNodeForPackage(DeskApp.class);
                String id = p.get("device_id", "");
                if (id.isEmpty()) {
                    id = java.util.UUID.randomUUID().toString();
                    p.put("device_id", id);
                }
                java.net.URI u = java.net.URI.create(WebSocket.normalizeUrl(server.trim()));
                String scheme = "wss".equalsIgnoreCase(u.getScheme()) ? "https" : "http";
                String port = u.getPort() > 0 ? ":" + u.getPort() : "";
                String counts = DeskPc.takeCounts();
                java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(
                        scheme + "://" + u.getHost() + port + "/api/plan"
                                + (counts.isEmpty() ? "" : "?u=" + java.net.URLEncoder.encode(counts, "UTF-8")))
                        .openConnection();
                h.setConnectTimeout(30_000);
                h.setReadTimeout(90_000);
                h.setRequestProperty("X-Device", id);
                boolean mac = DeskPc.mac();
                h.setRequestProperty("X-App", (mac ? "mac" : "windows") + "|"
                        + System.getProperty("jpackage.app-version", "dev") + "|"
                        + System.getProperty("os.name", "") + " " + System.getProperty("os.version", "") + "|"
                        + (mac ? "Mac" : "Windows PC") + "|en|" + System.getProperty("os.arch", ""));
                if (h.getResponseCode() == 200 && !counts.isEmpty()) DeskPc.clearCounts();
                h.disconnect();
            } catch (Exception ignored) {
                // No internet: counted next time.
            }
        }, "kindesk-count");
        t.setDaemon(true);
        t.start();
    }

    /** The Kindesk server: the built-in one, unless changed in Settings or by an invite link. */
    static String savedServer() {
        try {
            String s = Preferences.userNodeForPackage(DeskApp.class).get("server", "");
            return s == null || s.trim().isEmpty() ? Room.DEFAULT_SERVER : s;
        } catch (Exception e) {
            return Room.DEFAULT_SERVER;
        }
    }

    static String savedName(String fallback) {
        try {
            String n = Preferences.userNodeForPackage(DeskApp.class).get("name", "");
            return n == null || n.trim().isEmpty() ? fallback : n;
        } catch (Exception e) {
            return fallback;
        }
    }

    static void saveName(String name) {
        try {
            Preferences.userNodeForPackage(DeskApp.class).put("name", name == null ? "" : name.trim());
        } catch (Exception ignored) {
            // Not saved.
        }
    }

    static void saveServer(String server) {
        try {
            Preferences.userNodeForPackage(DeskApp.class).put("server", server == null ? "" : server.trim());
        } catch (Exception ignored) {
            // Not saved; will ask again next time.
        }
    }

    public static void main(String[] args) {
        String name = System.getProperty("user.name", "Computer");
        String mode = null;
        String joinHost = null;
        String joinCode = null;
        boolean share = false;
        boolean internet = false;
        String server = savedServer();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--server":
                    if (i + 1 < args.length) server = args[++i];
                    break;
                case "--internet":
                    internet = true;
                    break;
                case "--join-internet":
                    mode = "join";
                    joinHost = "";
                    if (i + 1 < args.length) joinCode = args[++i];
                    break;
                case "--name":
                    if (i + 1 < args.length) name = args[++i];
                    break;
                case "--host":
                    mode = "host";
                    break;
                case "--join":
                    mode = "join";
                    if (i + 2 < args.length) {
                        joinHost = args[++i];
                        joinCode = args[++i];
                    }
                    break;
                case "--share":
                    share = true;
                    break;
                default:
                    break;
            }
        }
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // Default look is fine.
        }
        final String fName = name;
        final String fMode = mode;
        final String fHost = joinHost;
        final String fCode = joinCode;
        final boolean fShare = share;
        final boolean fInternet = internet;
        final String fServer = server;
        SwingUtilities.invokeLater(() -> {
            DeskPlanner.startReminders();
            if ("host".equals(fMode)) {
                startHost(null, fName, fShare, fInternet, fServer);
            } else if ("join".equals(fMode) && fHost != null) {
                startJoin(null, fName, fHost, fCode, fShare, fServer);
            } else {
                RelayLink.warmUp(savedServer());
                countInstall(savedServer());
                new DeskHome(fName).setVisible(true);
            }
        });
    }

    /** Where this computer keeps scheduled meetings, history and the sign-in (private to this Windows user). */
    static java.io.File dataFolder() {
        String appData = System.getenv("APPDATA");
        java.io.File f = appData != null && !appData.isEmpty()
                ? new java.io.File(appData, "Kindesk")
                : new java.io.File(System.getProperty("user.home"), ".kindesk");
        f.mkdirs();
        return f;
    }

    static void startHost(JFrame from, String name, boolean shareNow, boolean internet, String server) {
        startHost(from, name, shareNow, internet, server, null);
    }

    /** Hosts with a fixed code (a scheduled meeting), or a new code when {@code fixedCode} is null. */
    static void startHost(JFrame from, String name, boolean shareNow, boolean internet, String server,
            String fixedCode) {
        String code = fixedCode != null ? fixedCode : SecureChannel.newCode();
        RoomHub hub;
        try {
            hub = new RoomHub(code);
            if (!shareNow) hub.startWithWaitingRoom(); // meetings: the host admits each person
            hub.start(Room.PORT);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(from,
                    "Could not start a meeting on this computer.\n"
                            + "Another Kindesk meeting may already be running.\n\n" + e.getMessage(),
                    "Kindesk", JOptionPane.ERROR_MESSAGE);
            return;
        }
        System.out.println("KINDESK HOST CODE " + code);
        System.out.println("KINDESK HOST ADDRESS " + String.join(", ", Net.localAddresses()));
        if (from != null) from.dispose();
        new DeskMeeting(name, "127.0.0.1", code, hub, shareNow, internet ? server : null).setVisible(true);
    }

    /** Kindesk Fleet from this computer: the phones and PCs that join show their screens only here. */
    static void startFleet(JFrame from, String name, String server) {
        String code = SecureChannel.newCode();
        RoomHub hub;
        try {
            hub = new RoomHub(code);
            hub.startAsFleet();
            hub.start(Room.PORT);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(from, "Could not start a Fleet on this computer.\n"
                    + "Another Kindesk meeting may already be running.\n\n" + e.getMessage(), "Kindesk",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (from != null) from.dispose();
        new DeskMeeting(name, "127.0.0.1", code, hub, false, server).setVisible(true);
    }

    /** An empty host address means: join through the internet server with just the code. */
    static void startJoin(JFrame from, String name, String host, String code, boolean shareNow, String server) {
        if (from != null) from.dispose();
        boolean viaInternet = host == null || host.trim().isEmpty();
        new DeskMeeting(name, viaInternet ? null : host.trim(), code, null, shareNow, viaInternet ? server : null)
                .setVisible(true);
    }

    // ------------------------------------------------------------------ shared look

    static Font font(int style, int size) {
        return new Font("Segoe UI", style, size);
    }

    static JButton button(String text, Color bg, Color fg) {
        JButton b = new JButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color c = getBackground();
                if (getModel().isPressed()) c = c.darker();
                else if (getModel().isRollover()) c = blend(c, Color.WHITE, 0.08f);
                if (!isEnabled()) c = blend(c, Color.GRAY, 0.5f);
                g2.setColor(c);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 16, 16));
                g2.dispose();
                super.paintComponent(g);
            }
        };
        b.setBackground(bg);
        b.setForeground(fg);
        b.setFont(font(Font.BOLD, 14));
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setBorder(new EmptyBorder(10, 18, 10, 18));
        return b;
    }

    static Color blend(Color a, Color b, float t) {
        return new Color(
                Math.round(a.getRed() * (1 - t) + b.getRed() * t),
                Math.round(a.getGreen() * (1 - t) + b.getGreen() * t),
                Math.round(a.getBlue() * (1 - t) + b.getBlue() * t));
    }

    static JTextField field(String placeholder) {
        JTextField f = new JTextField();
        f.setFont(font(Font.PLAIN, 15));
        f.setToolTipText(placeholder);
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(0xD8D4EC), 1, true),
                new EmptyBorder(8, 10, 8, 10)));
        f.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        return f;
    }

    static JLabel label(String text, int style, int size, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(font(style, size));
        l.setForeground(color);
        return l;
    }

    /** The Kindesk logo: violet rounded square, white K, teal "live" dot. */
    static final class Logo extends JComponent {
        private final int size;

        Logo(int size) {
            this.size = size;
            setPreferredSize(new Dimension(size, size));
            setMaximumSize(new Dimension(size, size));
        }

        @Override
        protected void paintComponent(Graphics g) {
            paintLogo((Graphics2D) g, size);
        }
    }

    /** The Kindesk logo picture (bundled in the app); null if missing. */
    private static final BufferedImage LOGO = loadLogo();

    private static BufferedImage loadLogo() {
        try (java.io.InputStream in = DeskApp.class.getResourceAsStream("logo.png")) {
            return in == null ? null : javax.imageio.ImageIO.read(in);
        } catch (Exception e) {
            return null;
        }
    }

    /** The Kindesk logo: violet rounded square with a white "K" and dot. */
    static void paintLogo(Graphics2D g0, int size) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        if (LOGO != null) {
            g.drawImage(LOGO, 0, 0, size, size, null);
            g.dispose();
            return;
        }
        // Drawn version of the same logo (used if the picture is missing).
        float s = size / 200f;
        g.scale(s, s);
        g.setColor(VIOLET);
        g.fill(new RoundRectangle2D.Float(0, 0, 200, 200, 90, 90));
        g.setColor(PAPER);
        g.setStroke(new BasicStroke(22, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Float(68, 36, 68, 114));
        g.draw(new Line2D.Float(68, 106, 136, 36));
        g.draw(new Line2D.Float(79, 83, 136, 154));
        g.fill(new Ellipse2D.Float(55, 137, 26, 26));
        g.dispose();
    }

    static List<BufferedImage> logoIcons() {
        List<BufferedImage> icons = new ArrayList<>();
        for (int size : new int[]{16, 32, 48, 64, 128}) {
            BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            paintLogo(g, size);
            g.dispose();
            icons.add(img);
        }
        return icons;
    }

    // ------------------------------------------------------------------ start window

    static final class StartWindow extends JFrame {

        StartWindow(String defaultName) {
            super("Kindesk");
            setIconImages(logoIcons());
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            setSize(460, 780);
            setLocationRelativeTo(null);

            JPanel root = new JPanel();
            root.setBackground(PAPER);
            root.setBorder(new EmptyBorder(28, 32, 20, 32));
            root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));

            Logo logo = new Logo(84);
            logo.setAlignmentX(0.5f);
            root.add(logo);
            root.add(Box.createVerticalStrut(12));
            JLabel title = label("Kindesk", Font.BOLD, 34, INK);
            title.setAlignmentX(0.5f);
            root.add(title);
            JLabel tag = label("Secure collaboration across every device", Font.PLAIN, 14, MUTED);
            tag.setAlignmentX(0.5f);
            root.add(tag);
            root.add(Box.createVerticalStrut(24));

            root.add(left(label("Your name", Font.BOLD, 13, VIOLET)));
            JTextField name = field("Your name");
            name.setText(savedName(defaultName));
            root.add(name);
            root.add(Box.createVerticalStrut(16));

            JButton create = button("Create meeting", VIOLET, PAPER);
            create.setAlignmentX(0.5f);
            create.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
            create.addActionListener(e -> {
                saveName(name.getText());
                startHost(this, name.getText(), false, true, savedServer());
            });
            root.add(create);
            root.add(Box.createVerticalStrut(26));

            root.add(left(label("Join a meeting", Font.BOLD, 13, VIOLET)));
            root.add(left(label("Paste the invite link or type the code", Font.PLAIN, 12, MUTED)));
            JTextField code = field("Link or code, e.g. K7PQM-4XWRT");
            root.add(code);
            root.add(Box.createVerticalStrut(10));
            JButton join = button("Join meeting", SOFT, VIOLET);
            join.setAlignmentX(0.5f);
            join.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
            join.addActionListener(e -> {
                String text = code.getText();
                String c = Room.findCode(text);
                if (c == null) {
                    JOptionPane.showMessageDialog(this,
                            "Paste the invite link or type the 10-character meeting code.",
                            "Kindesk", JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                String linkServer = Room.findServer(text);
                if (linkServer != null) saveServer(linkServer);
                saveName(name.getText());
                startJoin(this, name.getText(), "", c, false, savedServer());
            });
            root.add(join);
            root.add(Box.createVerticalStrut(18));
            JButton plan = button("Schedule, history & account", SOFT, VIOLET);
            plan.setAlignmentX(0.5f);
            plan.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
            plan.addActionListener(e -> {
                saveName(name.getText());
                DeskPlanner.open(this);
            });
            root.add(plan);
            root.add(Box.createVerticalGlue());

            JLabel privacy = new JLabel("<html><div style='text-align:center;width:300px'>"
                    + "Works on mobile data or any Wi-Fi. Screens, cameras and voices are locked with the "
                    + "meeting code; the Kindesk server only passes along locked data and never sees the code. "
                    + "Nothing is recorded. Nobody can control this computer unless you click Allow.</div></html>");
            privacy.setFont(font(Font.PLAIN, 12));
            privacy.setForeground(MUTED);
            privacy.setHorizontalAlignment(SwingConstants.CENTER);
            privacy.setAlignmentX(0.5f);
            root.add(privacy);
            root.add(Box.createVerticalStrut(10));

            JButton settings = button("Settings", PAPER, MUTED);
            settings.setFont(font(Font.PLAIN, 12));
            settings.setAlignmentX(0.5f);
            settings.addActionListener(e -> {
                String v = (String) JOptionPane.showInputDialog(this,
                        "Kindesk server (only change this if you run your own server):",
                        "Settings", JOptionPane.PLAIN_MESSAGE, null, null, savedServer());
                if (v != null) saveServer(v.trim().equals(Room.DEFAULT_SERVER) ? "" : v);
            });
            root.add(settings);

            setContentPane(root);
        }

        private static JComponent left(JComponent c) {
            JPanel p = new JPanel(new BorderLayout());
            p.setOpaque(false);
            p.add(c, BorderLayout.WEST);
            p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
            return p;
        }
    }
}
