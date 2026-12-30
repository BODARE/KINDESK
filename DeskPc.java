package app.kindesk;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.prefs.Preferences;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/**
 * PC check and the Windows fixes for remote help, like Phone check on Android:
 * keeps the computer awake while sharing, explains admin windows, camera / microphone privacy switches and the
 * firewall, and spots Windows security screens (UAC "Yes / No", lock screen) that no app can see or click.
 */
final class DeskPc {

    private DeskPc() {
    }

    static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    static boolean mac() {
        return System.getProperty("os.name", "").toLowerCase().contains("mac");
    }

    // ------------------------------------------------------------------ keep awake while sharing

    private static Process awake;
    private static int awakeUsers;

    /**
     * Stops Windows from sleeping or turning the screen off while Kindesk shares the screen or is being helped
     * (a laptop that sleeps in the middle of help looks like a frozen screen to the helper). Uses Windows'
     * own SetThreadExecutionState from a small hidden PowerShell that ends when Kindesk stops.
     */
    static synchronized void keepAwake(boolean on) {
        if (!windows() && !mac()) return;
        awakeUsers = Math.max(0, awakeUsers + (on ? 1 : -1));
        if (awakeUsers > 0 && awake == null && mac()) {
            try { // macOS's own tool; ends by itself if Kindesk closes
                awake = new ProcessBuilder("caffeinate", "-dis", "-w", String.valueOf(ProcessHandle.current().pid()))
                        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            } catch (Exception ignored) {
                awake = null;
            }
        } else if (awakeUsers > 0 && awake == null) {
            String ps = "$s='[DllImport(\"kernel32.dll\")] public static extern uint SetThreadExecutionState(uint f);';"
                    + "$k=Add-Type -MemberDefinition $s -Name KdAwake -Namespace Kd -PassThru;"
                    + "while($true){[void]$k::SetThreadExecutionState([uint32]'0x80000003');Start-Sleep -Seconds 30}";
            try {
                awake = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                        "-Command", ps).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start();
            } catch (Exception ignored) {
                awake = null; // No PowerShell: Windows may sleep as usual.
            }
        } else if (awakeUsers == 0 && awake != null) {
            awake.destroy();
            awake = null;
        }
    }

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Process p = awake;
            if (p != null) p.destroy();
        }));
    }

    // ------------------------------------------------------------------ admin

    private static volatile Boolean admin;

    /** True when Kindesk runs as administrator. "net session" works only for administrators. */
    static boolean isAdmin() {
        Boolean a = admin;
        if (a != null) return a;
        boolean r = false;
        if (windows()) {
            try {
                Process p = new ProcessBuilder("net", "session").redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                r = p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
            } catch (Exception ignored) {
                r = false;
            }
        }
        admin = r;
        return r;
    }

    /**
     * Restarts Kindesk as administrator, so the helper can also click in Task Manager, installers and other
     * admin windows (Windows ignores clicks from normal apps on those). Windows asks the owner first.
     */
    static boolean restartAsAdmin() {
        String exe = System.getProperty("jpackage.app-path", "");
        if (exe.isEmpty() || !new File(exe).exists()) return false;
        try {
            new ProcessBuilder("powershell.exe", "-NoProfile", "-Command",
                    "Start-Process -FilePath '" + exe.replace("'", "''") + "' -Verb RunAs").start()
                    .waitFor(20, java.util.concurrent.TimeUnit.SECONDS);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ Windows pages

    static void open(String target) {
        try {
            if (mac()) new ProcessBuilder("open", target).start();
            else new ProcessBuilder("cmd", "/c", "start", "", target).start();
        } catch (Exception ignored) {
            // Not Windows.
        }
    }

    static void openFirewall() {
        try {
            new ProcessBuilder("control.exe", "/name", "Microsoft.WindowsFirewall", "/page", "pageConfigureApps").start();
        } catch (Exception e) {
            open("ms-settings:windowsdefender");
        }
    }

    // ------------------------------------------------------------------ security screens

    /**
     * Windows shows UAC prompts, the lock screen and Ctrl+Alt+Del on a separate secure screen: every app,
     * Kindesk included, then captures only black. True when nearly the whole picture is black.
     */
    static boolean secureScreen(BufferedImage img) {
        if (img == null) return false;
        int w = img.getWidth(), h = img.getHeight(), dark = 0, n = 0;
        for (int y = 2; y < h; y += Math.max(1, h / 24)) {
            for (int x = 2; x < w; x += Math.max(1, w / 32)) {
                int rgb = img.getRGB(x, y);
                int s = ((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255);
                if (s < 12) dark++;
                n++;
            }
        }
        return n > 0 && dark * 100 >= n * 98;
    }

    // ------------------------------------------------------------------ usage counts (same as the phones)

    /** Counts a remote help step for the Phones tab in admin (counts only, like "Help improve Kindesk" on phones). */
    static void count(String key) {
        try {
            Preferences p = Preferences.userNodeForPackage(DeskApp.class);
            if (!p.getBoolean("usage_share", true)) return;
            p.putLong("u.f." + key, p.getLong("u.f." + key, 0) + 1);
        } catch (Exception ignored) {
            // Counting must never stop help.
        }
    }

    /** "f.c_ask=2,f.c_worked=1" for the server, then cleared. */
    static String takeCounts() {
        StringBuilder b = new StringBuilder();
        try {
            Preferences p = Preferences.userNodeForPackage(DeskApp.class);
            for (String k : p.keys()) {
                if (!k.startsWith("u.")) continue;
                long v = p.getLong(k, 0);
                if (v > 0) b.append(b.length() > 0 ? "," : "").append(k.substring(2)).append('=').append(v);
            }
        } catch (Exception ignored) {
            return "";
        }
        return b.toString();
    }

    static void clearCounts() {
        try {
            Preferences p = Preferences.userNodeForPackage(DeskApp.class);
            for (String k : p.keys()) if (k.startsWith("u.")) p.remove(k);
        } catch (Exception ignored) {
            // Sent again next time.
        }
    }

    // ------------------------------------------------------------------ PC check window

    static int screens() {
        try {
            return GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices().length;
        } catch (Exception e) {
            return 1;
        }
    }

    static int scalePercent() {
        try {
            GraphicsDevice d = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
            return (int) Math.round(d.getDefaultConfiguration().getDefaultTransform().getScaleX() * 100);
        } catch (Exception e) {
            return Math.round(Toolkit.getDefaultToolkit().getScreenResolution() * 100f / 96f);
        }
    }

    static void showCheck(Component parent) {
        java.awt.Window w = parent instanceof java.awt.Window ? (java.awt.Window) parent
                : parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JFrame owner = w instanceof JFrame ? (JFrame) w : null;
        String title = mac() ? "Mac check" : "PC check";
        JDialog d = new JDialog(owner, title, true);
        JPanel col = new JPanel();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        col.setBackground(Color.WHITE);

        JLabel head = new JLabel("<html><b style='font-size:15px'>" + title + "</b><br>"
                + "Turn these on once so meetings and remote help work smoothly on this computer.</html>");
        col.add(head);
        col.add(Box.createVerticalStrut(12));

        if (mac()) {
            macRows(col);
        } else {
            winRows(col);
        }
        int n = screens();
        int sc = scalePercent();
        col.add(row("\uD83D\uDDA5\uFE0F", n > 1 ? n + " screens" : "Screen",
                (n > 1 ? "Kindesk shares the main screen. Move the window you need help with to it. " : "")
                        + "Display scale " + sc + "%. Taps land in the right place at any scale.",
                windows() ? "Display" : null, () -> open("ms-settings:display")));
        boolean share = Preferences.userNodeForPackage(DeskApp.class).getBoolean("usage_share", true);
        col.add(row(share ? "\u2705" : "\u2B55", "Help improve Kindesk",
                "Sends counts only (system version, how often help worked), never screens, names or typing.",
                share ? "Turn off" : "Turn on", () -> {
                    Preferences.userNodeForPackage(DeskApp.class).putBoolean("usage_share", !share);
                    d.dispose();
                    showCheck(parent);
                }));
        finish(d, col, owner);
    }

    private static final String MAC_PRIVACY = "x-apple.systempreferences:com.apple.preference.security?";

    /** macOS asks for each of these once, in System Settings \u2192 Privacy & Security. */
    private static void macRows(JPanel col) {
        col.add(row("\uD83D\uDCFA", "Screen Recording",
                "Needed to share your screen. System Settings \u2192 Privacy & Security \u2192 Screen & System Audio "
                        + "Recording \u2192 switch on Kindesk, then quit and open Kindesk again. Without it, others see "
                        + "only your wallpaper.",
                "Open", () -> open(MAC_PRIVACY + "Privacy_ScreenCapture")));
        col.add(row("\uD83D\uDDB1\uFE0F", "Accessibility (remote help)",
                "Needed so a helper you allow can move the mouse and type. Privacy & Security \u2192 Accessibility "
                        + "\u2192 switch on Kindesk. Kindesk uses it only after you click Allow, with a red Stop bar.",
                "Open", () -> open(MAC_PRIVACY + "Privacy_Accessibility")));
        col.add(row("\uD83C\uDFA5", "Camera", "Privacy & Security \u2192 Camera \u2192 switch on Kindesk.",
                "Open", () -> open(MAC_PRIVACY + "Privacy_Camera")));
        col.add(row("\uD83C\uDF99\uFE0F", "Microphone", "Privacy & Security \u2192 Microphone \u2192 switch on Kindesk.",
                "Open", () -> open(MAC_PRIVACY + "Privacy_Microphone")));
        col.add(row("\u2705", "Sleep and screen off",
                "While you share or get help, Kindesk keeps this Mac awake. Normal sleep comes back after.", null, null));
        col.add(row("\u2139\uFE0F", "Password and security windows",
                "macOS hides password prompts and the lock screen from every app. Kindesk tells the helper, and you "
                        + "type the password yourself.", null, null));
    }

    private static void winRows(JPanel col) {
        boolean adm = isAdmin();
        col.add(row(adm ? "\u2705" : "\u2139\uFE0F", "Admin windows",
                adm ? "Kindesk runs as administrator, so a helper can also click in Task Manager, installers and "
                        + "other admin windows."
                        : "Windows ignores a helper's clicks in admin windows (Task Manager, installers, some settings). "
                        + "If you need help there, restart Kindesk as administrator. Windows will ask you first.",
                adm ? null : "Restart as admin", () -> {
                    if (restartAsAdmin()) System.exit(0);
                }));
        col.add(row("\u2139\uFE0F", "Windows security screens",
                "\"Do you want to allow this app…?\" (Yes / No) prompts, the lock screen and Ctrl+Alt+Del are hidden "
                        + "from every app. Kindesk tells the helper, and you click Yes or unlock yourself.",
                null, null));
        col.add(row("\u2705", "Sleep and screen off",
                "While you share or get help, Kindesk keeps this computer awake. Normal sleep comes back after.",
                "Power settings", () -> open("ms-settings:powersleep")));
        col.add(row("\uD83C\uDFA5", "Camera for apps",
                "Windows Settings \u2192 Privacy \u2192 Camera: switch on \"Let desktop apps access your camera\".",
                "Open", () -> open("ms-settings:privacy-webcam")));
        col.add(row("\uD83C\uDF99\uFE0F", "Microphone for apps",
                "Windows Settings \u2192 Privacy \u2192 Microphone: switch on \"Let desktop apps access your "
                        + "microphone\".",
                "Open", () -> open("ms-settings:privacy-microphone")));
        col.add(row("\uD83D\uDEE1\uFE0F", "Firewall (same Wi-Fi meetings)",
                "If Windows asked about Kindesk, Allow on Private networks. Over the internet nothing is needed.",
                "Firewall", DeskPc::openFirewall));
    }

    private static void finish(JDialog d, JPanel col, JFrame owner) {
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bottom.setBackground(Color.WHITE);
        JButton done = new JButton("Done");
        done.addActionListener(e -> d.dispose());
        bottom.add(done);

        JScrollPane sp = new JScrollPane(col);
        sp.setBorder(null);
        sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        d.getContentPane().add(sp, BorderLayout.CENTER);
        d.getContentPane().add(bottom, BorderLayout.SOUTH);
        d.setSize(700, 660);
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }

    private static JPanel row(String icon, String title, String text, String button, Runnable action) {
        JPanel r = new JPanel(new BorderLayout(12, 0));
        r.setBackground(new Color(0xF6F4FF));
        r.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 8, 0, Color.WHITE),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        JLabel i = new JLabel(icon);
        i.setFont(i.getFont().deriveFont(Font.PLAIN, 20f));
        r.add(i, BorderLayout.WEST);
        r.add(new JLabel("<html><div style='width:330px'><b>" + title + "</b><br><span style='color:#555'>" + text
                + "</span></div></html>"), BorderLayout.CENTER);
        if (button != null) {
            JButton b = new JButton(button);
            b.addActionListener(e -> action.run());
            JPanel w = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
            w.setOpaque(false);
            w.add(b);
            r.add(w, BorderLayout.EAST);
        }
        r.setAlignmentX(Component.LEFT_ALIGNMENT);
        r.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, r.getPreferredSize().height + 20));
        return r;
    }
}
