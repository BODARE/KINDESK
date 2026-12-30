package app.kindesk;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.prefs.Preferences;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Kindesk AI on Windows and Mac, the same as on phones: same server, same plan and AI credits.
 * Ask about a meeting, AI minutes, and the document / screen reader (explains a bill, letter or screen and
 * warns about scams). Text goes to the Kindesk server only when the person clicks, and is not stored there.
 */
final class DeskAi {

    private DeskAi() {
    }

    static final String[] LANG_NAMES = {"English", "हिन्दी (Hindi)", "मराठी (Marathi)"};
    static final String[] LANG_CODES = {"en", "hi", "mr"};

    static String lang() {
        return Preferences.userNodeForPackage(DeskApp.class).get("ai_lang", "en");
    }

    static void setLang(String code) {
        Preferences.userNodeForPackage(DeskApp.class).put("ai_lang", code);
    }

    static String device() {
        Preferences p = Preferences.userNodeForPackage(DeskApp.class);
        String id = p.get("device_id", "");
        if (id.isEmpty()) {
            id = java.util.UUID.randomUUID().toString();
            p.put("device_id", id);
        }
        return id;
    }

    // ------------------------------------------------------------------ server

    static String call(String path, String form) throws Exception {
        URI u = URI.create(WebSocket.normalizeUrl(DeskApp.savedServer().trim()));
        String scheme = "wss".equalsIgnoreCase(u.getScheme()) ? "https" : "http";
        String port = u.getPort() > 0 ? ":" + u.getPort() : "";
        HttpURLConnection h = (HttpURLConnection) new URL(scheme + "://" + u.getHost() + port + path).openConnection();
        try {
            h.setConnectTimeout(30_000);
            h.setReadTimeout(120_000);
            h.setRequestMethod(form == null ? "GET" : "POST");
            h.setRequestProperty("X-Device", device());
            Account acc = Account.load(DeskApp.dataFolder());
            if (acc != null && acc.token() != null) h.setRequestProperty("Authorization", "Bearer " + acc.token());
            if (form != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (OutputStream o = h.getOutputStream()) {
                    o.write(form.getBytes(StandardCharsets.UTF_8));
                }
            }
            InputStream in = h.getResponseCode() < 400 ? h.getInputStream() : h.getErrorStream();
            if (in == null) return "";
            try (InputStream r = in) {
                return new String(r.readAllBytes(), StandardCharsets.UTF_8);
            }
        } finally {
            h.disconnect();
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private static String raw(String json, String name) {
        int i = json.indexOf("\"" + name + "\":");
        if (i < 0) return null;
        int s = i + name.length() + 3, e = s;
        while (e < json.length() && ",}".indexOf(json.charAt(e)) < 0) e++;
        return json.substring(s, e).trim();
    }

    /** {plan, used, limit, aiOn} as text, or null without internet. */
    static String[] plan() {
        try {
            String j = call("/api/plan", null);
            String plan = KindeskJson.str(j, "plan");
            return new String[] {plan == null ? "free" : plan, String.valueOf(raw(j, "used")),
                    String.valueOf(raw(j, "limit")), String.valueOf(raw(j, "ai"))};
        } catch (Exception e) {
            return null;
        }
    }

    /** {ok|error, text}. op: minutes, ask, translate. */
    static String[] ai(String op, String text, String q) {
        return answer("op=" + enc(op) + "&device=" + enc(device()) + "&text=" + enc(text) + "&q=" + enc(q)
                + "&lang=" + enc(lang()) + "&to=" + enc(lang()));
    }

    static String[] doc(BufferedImage img) {
        return answer("op=doc&device=" + enc(device()) + "&lang=" + enc(lang()) + "&img="
                + enc(java.util.Base64.getEncoder().encodeToString(jpeg(img))));
    }

    private static String[] answer(String body) {
        try {
            String j = call("/api/ai", body);
            if ("true".equals(raw(j, "ok"))) return new String[] {"ok", KindeskJson.str(j, "text")};
            String err = KindeskJson.str(j, "error");
            return new String[] {"error", err == null ? "The AI did not answer." : err};
        } catch (Exception e) {
            return new String[] {"error", "Could not reach the Kindesk server. Check the internet."};
        }
    }

    /** At most 1600 px and under 1.5 MB, as the server needs. */
    static byte[] jpeg(BufferedImage src) {
        try {
            for (int max = 1600; ; max -= 300) {
                double k = Math.min(1.0, max / (double) Math.max(src.getWidth(), src.getHeight()));
                int w = Math.max(1, (int) (src.getWidth() * k)), h = Math.max(1, (int) (src.getHeight() * k));
                BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = out.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(src, 0, 0, w, h, null);
                g.dispose();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                ImageIO.write(out, "jpg", b);
                if (b.size() < 1_400_000 || max < 700) return b.toByteArray();
            }
        } catch (Exception e) {
            return new byte[0];
        }
    }

    // ------------------------------------------------------------------ windows

    /** Runs one AI action off the screen thread with a "working" box, then shows the answer. */
    static void run(Component parent, String working, java.util.function.Supplier<String[]> job, String title) {
        JFrame owner = owner(parent);
        JDialog wait = new JDialog(owner, "Kindesk AI", false);
        wait.add(new JLabel("   " + working + "   "));
        wait.setSize(360, 90);
        wait.setLocationRelativeTo(owner);
        wait.setVisible(true);
        new Thread(() -> {
            String[] r = job.get();
            SwingUtilities.invokeLater(() -> {
                wait.dispose();
                if (!"ok".equals(r[0])) {
                    JOptionPane.showMessageDialog(owner, r[1], "Kindesk AI", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                showText(owner, title, r[1] + "\n\nAI can make mistakes. Check names, numbers and dates.");
            });
        }, "kindesk-ai").start();
    }

    static void showText(Component parent, String title, String text) {
        JTextArea a = new JTextArea(text, 18, 56);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setEditable(false);
        a.setFont(DeskApp.font(java.awt.Font.PLAIN, 15));
        a.setCaretPosition(0);
        Object[] opts = {"Copy", "Close"};
        int r = JOptionPane.showOptionDialog(parent, new JScrollPane(a), title, JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, opts, opts[1]);
        if (r == 0) {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(text), null);
        }
    }

    private static JFrame owner(Component c) {
        java.awt.Window w = c instanceof java.awt.Window ? (java.awt.Window) c
                : c == null ? null : SwingUtilities.getWindowAncestor(c);
        return w instanceof JFrame ? (JFrame) w : null;
    }

    /** Home → AI tools. */
    static void tools(Component parent) {
        JFrame owner = owner(parent);
        JDialog d = new JDialog(owner, "Kindesk AI tools", true);
        JPanel col = new JPanel();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JLabel planLine = new JLabel("Checking your plan…");
        col.add(planLine);
        new Thread(() -> {
            String[] p = plan();
            SwingUtilities.invokeLater(() -> planLine.setText(p == null ? "Offline: AI needs the internet."
                    : "Plan: " + cap(p[0]) + "  ·  AI credits used this month: " + p[1] + " of " + p[2]
                    + ("false".equals(p[3]) ? "  ·  AI is not switched on yet on the server" : "")));
        }, "kindesk-plan").start();

        JPanel langRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 8));
        langRow.add(new JLabel("Answer in:  "));
        JComboBox<String> lang = new JComboBox<>(LANG_NAMES);
        for (int i = 0; i < LANG_CODES.length; i++) if (LANG_CODES[i].equals(lang())) lang.setSelectedIndex(i);
        lang.addActionListener(e -> setLang(LANG_CODES[lang.getSelectedIndex()]));
        langRow.add(lang);
        langRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        col.add(langRow);

        col.add(tool("Explain my screen", "Reads what is on this screen now (a bill, form, message, error) and "
                + "explains it simply. Warns if it looks like a scam. 8 credits.", () -> {
                    d.dispose();
                    explainScreen(parent);
                }));
        col.add(tool("Read a photo or scan", "Choose a photo or scan of a paper (JPG or PNG) to have it read and "
                + "explained. 8 credits.", () -> {
                    d.dispose();
                    readFile(parent);
                }));
        col.add(tool("Translate text", "Paste any text and get it in your chosen language. 1 credit.", () -> {
            d.dispose();
            translate(parent);
        }));
        JLabel note = new JLabel("<html><div style='width:420px;color:#666'>In a meeting, use the AI button for "
                + "minutes and questions about the meeting. Text and pictures go to the Kindesk server and its AI "
                + "provider only when you click, and are not stored.</div></html>");
        note.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        col.add(note);
        JButton close = new JButton("Close");
        close.addActionListener(e -> d.dispose());
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bottom.add(close);
        d.getContentPane().add(col, BorderLayout.CENTER);
        d.getContentPane().add(bottom, BorderLayout.SOUTH);
        d.pack();
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }

    private static String cap(String s) {
        return s == null || s.isEmpty() ? "Free" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static JPanel tool(String title, String text, Runnable action) {
        JPanel r = new JPanel(new BorderLayout(12, 0));
        r.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        r.add(new JLabel("<html><div style='width:330px'><b>" + title + "</b><br><span style='color:#555'>" + text
                + "</span></div></html>"), BorderLayout.CENTER);
        JButton b = new JButton("Open");
        b.addActionListener(e -> action.run());
        JPanel w = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        w.add(b);
        r.add(w, BorderLayout.EAST);
        r.setAlignmentX(Component.LEFT_ALIGNMENT);
        return r;
    }

    static void explainScreen(Component parent) {
        JFrame owner = owner(parent);
        int ok = JOptionPane.showConfirmDialog(owner, "Kindesk will hide its window, take one picture of your main "
                + "screen and send it to Kindesk AI to explain.\nClose anything private first (bank pages, "
                + "passwords).", "Explain my screen", JOptionPane.OK_CANCEL_OPTION);
        if (ok != JOptionPane.OK_OPTION) return;
        if (owner != null) owner.setState(java.awt.Frame.ICONIFIED);
        new Thread(() -> {
            BufferedImage shot;
            try {
                Thread.sleep(900);
                Rectangle r = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                        .getDefaultConfiguration().getBounds();
                shot = new Robot().createScreenCapture(r);
            } catch (Exception e) {
                shot = null;
            }
            BufferedImage img = shot;
            SwingUtilities.invokeLater(() -> {
                if (owner != null) owner.setState(java.awt.Frame.NORMAL);
                if (img == null || DeskPc.secureScreen(img)) {
                    JOptionPane.showMessageDialog(owner, DeskPc.mac()
                            ? "The picture was empty. Switch on Screen Recording for Kindesk in Mac check."
                            : "Could not take a picture of the screen.");
                    return;
                }
                DeskPc.count("ai_screen");
                run(owner, "Kindesk AI is reading your screen…", () -> doc(img), "Your screen, explained");
            });
        }, "kindesk-shot").start();
    }

    static void readFile(Component parent) {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("Photos and scans (JPG, PNG)", "jpg", "jpeg", "png", "bmp", "gif"));
        if (fc.showOpenDialog(owner(parent)) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        BufferedImage img;
        try {
            img = ImageIO.read(f);
        } catch (Exception e) {
            img = null;
        }
        if (img == null) {
            JOptionPane.showMessageDialog(owner(parent), "Choose a JPG or PNG picture. For a PDF, open it and use "
                    + "Explain my screen.");
            return;
        }
        BufferedImage pic = img;
        DeskPc.count("ai_doc");
        run(parent, "Kindesk AI is reading " + f.getName() + "…", () -> doc(pic), f.getName() + ", explained");
    }

    static void translate(Component parent) {
        JTextArea a = new JTextArea(8, 44);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        int r = JOptionPane.showConfirmDialog(owner(parent), new JScrollPane(a), "Paste the text to translate",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION || a.getText().trim().isEmpty()) return;
        String text = a.getText().trim();
        DeskPc.count("ai_translate");
        run(parent, "Translating…", () -> ai("translate", text, ""), "Translation");
    }

    /** Meeting → AI: minutes or a question about what was noted. */
    static void meetingMenu(Component parent, String notesText) {
        JFrame owner = owner(parent);
        if (notesText == null || notesText.trim().length() < 40) {
            JOptionPane.showMessageDialog(owner, "AI works from what was said and the public chat. Turn on Notes "
                    + "first, and ask people on phones to turn on captions.", "Kindesk AI",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Object[] opts = {"AI minutes", "Ask a question", "Cancel"};
        int r = JOptionPane.showOptionDialog(owner, "Kindesk AI uses the meeting notes so far.", "Kindesk AI",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, opts, opts[0]);
        if (r == 0) {
            DeskPc.count("ai_minutes");
            run(owner, "Kindesk AI is writing the minutes…", () -> ai("minutes", notesText, ""), "AI minutes");
        } else if (r == 1) {
            String q = JOptionPane.showInputDialog(owner, "Your question about this meeting:");
            if (q == null || q.trim().isEmpty()) return;
            DeskPc.count("ai_ask");
            run(owner, "Thinking…", () -> ai("ask", notesText, q.trim()), "Answer");
        }
    }
}
