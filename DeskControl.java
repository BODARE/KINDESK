package app.kindesk;

import java.awt.AWTException;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.Set;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

/**
 * Lets an ALLOWED room member move this computer's mouse and type on its keyboard.
 * While someone is in control, a red bar stays on top of the screen with a Stop button.
 */
final class DeskControl {

    private Robot robot;
    private volatile int controllerId = -1;
    private JWindow banner;
    private final Set<Integer> heldKeys = new HashSet<>();
    private final Set<Integer> heldButtons = new HashSet<>();

    int controllerId() {
        return controllerId;
    }

    boolean isControlled() {
        return controllerId >= 0;
    }

    /** Called on the Swing thread after the owner clicked Allow. */
    boolean allow(int id, String name, Runnable onStop) {
        try {
            if (robot == null) robot = new Robot();
        } catch (AWTException e) {
            return false;
        }
        controllerId = id;
        showBanner(name, onStop);
        return true;
    }

    /** Called on the Swing thread when control ends for any reason. */
    void end() {
        controllerId = -1;
        releaseEverything();
        if (banner != null) {
            banner.dispose();
            banner = null;
        }
    }

    /** Runs one remote action. Only called for the allowed controller. */
    void apply(int fromId, Room.Input in) {
        if (fromId != controllerId || robot == null) return;
        Rectangle r = DeskShare.screenBounds();
        int x = r.x + Math.round(in.x * (r.width - 1));
        int y = r.y + Math.round(in.y * (r.height - 1));
        synchronized (this) {
            switch (in.action) {
                case Room.IN_MOVE:
                    robot.mouseMove(x, y);
                    break;
                case Room.IN_DOWN: {
                    robot.mouseMove(x, y);
                    int mask = buttonMask(in.code);
                    robot.mousePress(mask);
                    heldButtons.add(mask);
                    break;
                }
                case Room.IN_UP: {
                    robot.mouseMove(x, y);
                    int mask = buttonMask(in.code);
                    robot.mouseRelease(mask);
                    heldButtons.remove(mask);
                    break;
                }
                case Room.IN_CLICK:
                    robot.mouseMove(x, y);
                    robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                    robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                    break;
                case Room.IN_WHEEL:
                    robot.mouseWheel(Math.max(-10, Math.min(10, in.code)));
                    break;
                case Room.IN_KEY_DOWN:
                    try {
                        robot.keyPress(in.code);
                        heldKeys.add(in.code);
                    } catch (IllegalArgumentException ignored) {
                        // Key not available on this keyboard.
                    }
                    break;
                case Room.IN_KEY_UP:
                    try {
                        robot.keyRelease(in.code);
                    } catch (IllegalArgumentException ignored) {
                        // Key not available on this keyboard.
                    }
                    heldKeys.remove(in.code);
                    break;
                case Room.IN_CHAR:
                    typeChar(in.code); // a phone helper types characters, not keys
                    break;
                case Room.IN_GLOBAL:
                    phoneButton(in.code); // a phone helper's Back / Home / Recents
                    break;
                default:
                    break;
            }
        }
    }

    /**
     * 1 = left (or "the screen I look at" from a phone), 2 = left too (a phone's Fleet copy), 3 = right,
     * 4 = middle (computers send 4 for the middle button).
     */
    private static int buttonMask(int code) {
        if (code == 3) return InputEvent.BUTTON3_DOWN_MASK;
        if (code == 4) return InputEvent.BUTTON2_DOWN_MASK;
        return InputEvent.BUTTON1_DOWN_MASK;
    }

    // ------------------------------------------------------------------ typing from phones, phone buttons

    private final StringBuilder pendingText = new StringBuilder();
    private final java.util.concurrent.ScheduledExecutorService typer =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "kindesk-typer");
                t.setDaemon(true);
                return t;
            });
    private java.util.concurrent.ScheduledFuture<?> flush;

    private static int menuKey() {
        return DeskPc.mac() ? KeyEvent.VK_META : KeyEvent.VK_CONTROL;
    }

    private void tapKey(int... keys) {
        try {
            for (int k : keys) robot.keyPress(k);
            for (int i = keys.length - 1; i >= 0; i--) robot.keyRelease(keys[i]);
        } catch (IllegalArgumentException ignored) {
            // Not on this keyboard.
        }
    }

    /** Characters arrive one by one; they are pasted together (works for Hindi, Marathi and emoji too). */
    private void typeChar(int cp) {
        if (cp == 8 || cp == 10) {
            flushText();
            tapKey(cp == 8 ? KeyEvent.VK_BACK_SPACE : KeyEvent.VK_ENTER);
            return;
        }
        pendingText.appendCodePoint(cp);
        if (flush != null) flush.cancel(false);
        flush = typer.schedule(() -> {
            synchronized (DeskControl.this) {
                flushText();
            }
        }, 150, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void flushText() {
        if (pendingText.length() == 0 || robot == null) return;
        String text = pendingText.toString();
        pendingText.setLength(0);
        paste(text);
    }

    /** Puts the text on the clipboard, presses Ctrl+V (Cmd+V on Mac), then puts the old clipboard back. */
    private void paste(String text) {
        java.awt.datatransfer.Clipboard cb = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard();
        java.awt.datatransfer.Transferable old = null;
        try {
            old = cb.getContents(null);
            cb.setContents(new java.awt.datatransfer.StringSelection(text), null);
            robot.delay(40);
            tapKey(menuKey(), KeyEvent.VK_V);
            robot.delay(120);
        } catch (Exception ignored) {
            // Clipboard busy: the text is lost, the helper types again.
        }
        java.awt.datatransfer.Transferable back = old;
        if (back != null) {
            typer.schedule(() -> {
                try {
                    cb.setContents(back, null);
                } catch (Exception ignored) {
                    // Leave it.
                }
            }, 500, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }

    private void phoneButton(int code) {
        boolean mac = DeskPc.mac();
        switch (code) {
            case Room.GLOBAL_BACK:
                if (mac) tapKey(KeyEvent.VK_META, KeyEvent.VK_OPEN_BRACKET);
                else tapKey(KeyEvent.VK_ALT, KeyEvent.VK_LEFT);
                break;
            case Room.GLOBAL_HOME:
                if (mac) tapKey(KeyEvent.VK_F11);
                else tapKey(KeyEvent.VK_WINDOWS, KeyEvent.VK_D); // show the desktop
                break;
            default:
                if (mac) tapKey(KeyEvent.VK_META, KeyEvent.VK_TAB);
                else tapKey(KeyEvent.VK_ALT, KeyEvent.VK_TAB);
                break;
        }
    }

    // ------------------------------------------------------------------ Kindesk Fleet on a computer

    /**
     * One smart Fleet command from the controller this owner allowed. Returns "done:" or "miss:label" for the
     * controller's screen. Phone-only commands (an Android app) are skipped.
     */
    String fleet(int fromId, String op, String arg) {
        if (fromId != controllerId || robot == null) return "";
        synchronized (this) {
            switch (op) {
                case "url": {
                    String u = arg.trim();
                    if (!u.matches("(?i)https?://\\S+")) u = "https://" + u;
                    try {
                        java.awt.Desktop.getDesktop().browse(java.net.URI.create(u));
                        return "done:";
                    } catch (Exception e) {
                        return "miss:" + u;
                    }
                }
                case "type":
                    paste(arg);
                    return "done:";
                case "enter":
                    tapKey(KeyEvent.VK_ENTER);
                    return "done:";
                case "home":
                    phoneButton(Room.GLOBAL_HOME);
                    return "done:";
                case "back":
                    phoneButton(Room.GLOBAL_BACK);
                    return "done:";
                case "scroll":
                    robot.mouseWheel("down".equals(arg) ? 6 : -6);
                    return "done:";
                case "click": {
                    java.awt.Point p = DeskFleet.findByName(arg);
                    if (p == null) return "miss:" + arg;
                    robot.mouseMove(p.x, p.y);
                    robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                    robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                    return "done:";
                }
                case "pcapp":
                    return DeskFleet.openApp(arg) ? "done:" : "miss:" + arg;
                default:
                    return ""; // Android-only (app by package, volume)
            }
        }
    }

    /** Never leave a key or mouse button stuck down when control ends. */
    private synchronized void releaseEverything() {
        if (robot == null) return;
        for (int k : heldKeys) {
            try {
                robot.keyRelease(k);
            } catch (IllegalArgumentException ignored) {
                // Ignore.
            }
        }
        for (int b : heldButtons) robot.mouseRelease(b);
        heldKeys.clear();
        heldButtons.clear();
    }

    private void showBanner(String name, Runnable onStop) {
        if (banner != null) banner.dispose();
        JWindow w = new JWindow();
        w.setAlwaysOnTop(true);
        JPanel p = new JPanel(new BorderLayout(14, 0));
        p.setBackground(DeskApp.RED);
        p.setBorder(new EmptyBorder(8, 16, 8, 8));
        JLabel text = new JLabel(name + " is controlling this computer");
        text.setForeground(DeskApp.PAPER);
        text.setFont(DeskApp.font(Font.BOLD, 14));
        p.add(text, BorderLayout.CENTER);
        JButton stop = DeskApp.button("Stop control", DeskApp.PAPER, DeskApp.RED);
        stop.addActionListener(e -> SwingUtilities.invokeLater(onStop));
        p.add(stop, BorderLayout.EAST);
        w.setContentPane(p);
        w.pack();
        Rectangle r = DeskShare.screenBounds();
        Dimension d = w.getSize();
        w.setLocation(r.x + (r.width - d.width) / 2, r.y + 8);
        w.setVisible(true);
        banner = w;
    }
}
