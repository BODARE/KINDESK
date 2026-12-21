package app.kindesk;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.geom.Path2D;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Windows: drawing on shared screens, sending and receiving files, and the class quiz. */
final class DeskTools {

    static final Color[] COLORS = {new Color(0xFF3B30), new Color(0xFFD60A), new Color(0x13C2B3), Color.WHITE};

    private final JFrame frame;
    private final RoomClient client;
    private final java.util.function.IntFunction<String> nameOf;
    private final java.util.function.Consumer<String> toast;

    DeskTools(JFrame frame, RoomClient client, java.util.function.IntFunction<String> nameOf,
              java.util.function.Consumer<String> toast) {
        this.frame = frame;
        this.client = client;
        this.nameOf = nameOf;
        this.toast = toast;
    }

    // ------------------------------------------------------------------ drawing ("tap here")

    static final class Mark {
        final int owner;
        final byte kind;
        final int color;
        final float[] pts;
        final long at = System.currentTimeMillis();

        Mark(int owner, byte kind, int color, float[] pts) {
            this.owner = owner;
            this.kind = kind;
            this.color = color;
            this.pts = pts;
        }
    }

    final List<Mark> marks = java.util.Collections.synchronizedList(new ArrayList<>());
    boolean drawing;
    private List<Float> segment;
    private long downAt;
    private long lastSent;
    private int downX;
    private int downY;
    private boolean moved;

    void received(int owner, byte kind, int color, short[] points) {
        if (kind == Room.PT_CLEAR) {
            synchronized (marks) {
                marks.removeIf(m -> m.owner == owner);
            }
            return;
        }
        float[] f = new float[points.length];
        for (int i = 0; i < f.length; i++) f[i] = points[i] / 10000f;
        marks.add(new Mark(owner, kind, color, f));
    }

    private void send(int owner, byte kind, float[] pts) {
        short[] s = new short[pts == null ? 0 : pts.length];
        for (int i = 0; i < s.length; i++) s[i] = (short) Math.max(0, Math.min(10000, Math.round(pts[i] * 10000)));
        client.sendPointer(owner, kind, 0, s);
        if (kind == Room.PT_CLEAR) {
            synchronized (marks) {
                marks.removeIf(m -> m.owner == owner);
            }
        } else {
            marks.add(new Mark(owner, kind, 0, pts));
        }
    }

    void clear(int owner) {
        send(owner, Room.PT_CLEAR, null);
    }

    /** Mouse on the big screen while Draw is on. p is 0..1 on the shared screen (null outside it). */
    void mouse(int owner, int action, float[] p, int x, int y) {
        if (p == null) return;
        long now = System.currentTimeMillis();
        if (action == Room.IN_DOWN) {
            segment = new ArrayList<>(Arrays.asList(p[0], p[1]));
            downAt = now;
            lastSent = now;
            downX = x;
            downY = y;
            moved = false;
        } else if (action == Room.IN_MOVE && segment != null) {
            if (Math.hypot(x - downX, y - downY) > 6) moved = true;
            segment.add(p[0]);
            segment.add(p[1]);
            if (moved && (now - lastSent > 90 || segment.size() > 2 * Room.MAX_POINTER_POINTS - 4)) {
                flush(owner, false);
                lastSent = now;
            }
        } else if (action == Room.IN_UP && segment != null) {
            if (!moved && now - downAt < 600) {
                send(owner, Room.PT_TAP, new float[] {p[0], p[1]});
            } else {
                segment.add(p[0]);
                segment.add(p[1]);
                flush(owner, true);
            }
            segment = null;
        }
    }

    private void flush(int owner, boolean last) {
        if (segment == null || segment.size() < 4) return;
        float[] pts = new float[segment.size()];
        for (int i = 0; i < pts.length; i++) pts[i] = segment.get(i);
        send(owner, Room.PT_STROKE, pts);
        float lx = segment.get(segment.size() - 2);
        float ly = segment.get(segment.size() - 1);
        segment.clear();
        if (!last) {
            segment.add(lx);
            segment.add(ly);
        }
    }

    /** Paints the marks for one person's screen inside the rectangle where their picture is drawn. */
    void paint(Graphics2D g, int owner, Rectangle r) {
        if (r == null) return;
        long now = System.currentTimeMillis();
        float unit = Math.max(r.width, r.height) / 100f;
        List<Mark> list = new ArrayList<>();
        synchronized (marks) {
            marks.removeIf(m -> now - m.at > 6000);
            for (Mark m : marks) if (m.owner == owner) list.add(m);
        }
        for (Mark m : list) {
            long age = now - m.at;
            if (age > 5000) continue;
            int a = age < 4200 ? 255 : (int) (255 * (5000 - age) / 800f);
            Color c = COLORS[Math.floorMod(m.color, COLORS.length)];
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, a)));
            if (m.kind == Room.PT_TAP && m.pts.length >= 2) {
                float cx = r.x + m.pts[0] * r.width;
                float cy = r.y + m.pts[1] * r.height;
                float pulse = (age % 900) / 900f;
                g.setStroke(new BasicStroke(unit * 0.9f));
                float rad = unit * (3.5f + 1.5f * pulse);
                g.drawOval(Math.round(cx - rad), Math.round(cy - rad), Math.round(rad * 2), Math.round(rad * 2));
            } else if (m.pts.length >= 4) {
                Path2D.Float p = new Path2D.Float();
                p.moveTo(r.x + m.pts[0] * r.width, r.y + m.pts[1] * r.height);
                for (int i = 2; i + 1 < m.pts.length; i += 2) p.lineTo(r.x + m.pts[i] * r.width, r.y + m.pts[i + 1] * r.height);
                g.setStroke(new BasicStroke(unit * 0.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(p);
            }
        }
    }

    // ------------------------------------------------------------------ files

    private static final class In {
        String name;
        long size;
        long got;
        boolean broken;
        File file;
        OutputStream out;
    }

    private final Map<String, In> incoming = new ConcurrentHashMap<>();
    private volatile boolean sending;

    void pickAndSend(Map<Integer, Room.Person> people, int myId) {
        if (sending) {
            toast.accept("A file is still being sent. Wait a moment.");
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Send a file (up to 25 MB)");
        if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (f == null || !f.isFile()) return;
        if (f.length() <= 0 || f.length() > Room.MAX_FILE) {
            JOptionPane.showMessageDialog(frame, "Files up to 25 MB can be sent.");
            return;
        }
        List<Room.Person> others = new ArrayList<>();
        synchronized (people) {
            for (Room.Person p : people.values()) if (p.id != myId) others.add(p);
        }
        if (others.isEmpty()) {
            toast.accept("No one else is here yet.");
            return;
        }
        int target = others.get(0).id;
        if (others.size() > 1) {
            String[] names = new String[others.size() + 1];
            names[0] = "Everyone";
            for (int i = 0; i < others.size(); i++) names[i + 1] = others.get(i).name;
            Object pick = JOptionPane.showInputDialog(frame, "Send \"" + f.getName() + "\" to:", "Send a file",
                    JOptionPane.QUESTION_MESSAGE, null, names, names[0]);
            if (pick == null) return;
            int at = Arrays.asList(names).indexOf(pick);
            target = at <= 0 ? -1 : others.get(at - 1).id;
        }
        int to = target;
        sending = true;
        toast.accept("Sending " + f.getName() + "…");
        Thread t = new Thread(() -> {
            int id = new java.util.Random().nextInt(Integer.MAX_VALUE);
            boolean ok = false;
            try (InputStream in = new FileInputStream(f)) {
                String mime = Files.probeContentType(f.toPath());
                byte[] meta = (f.getName().replaceAll("[\\t\\n]", " ") + "\t" + (mime == null ? "" : mime))
                        .getBytes(StandardCharsets.UTF_8);
                long size = f.length();
                client.sendFilePart(to, Room.FL_OFFER, ByteBuffer.allocate(12 + meta.length).putInt(id).putLong(size)
                        .put(meta).array());
                byte[] buf = new byte[Room.FILE_CHUNK];
                long sent = 0;
                while (sent < size) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, size - sent));
                    if (n <= 0) break;
                    while (!client.roomForFile()) Thread.sleep(40);
                    client.sendFilePart(to, Room.FL_CHUNK, ByteBuffer.allocate(8 + n).putInt(id).putInt((int) sent)
                            .put(buf, 0, n).array());
                    sent += n;
                    Thread.sleep(15);
                }
                if (sent == size) {
                    client.sendFilePart(to, Room.FL_DONE, ByteBuffer.allocate(4).putInt(id).array());
                    ok = true;
                }
            } catch (Exception e) {
                client.sendFilePart(to, Room.FL_CANCEL, ByteBuffer.allocate(4).putInt(id).array());
            } finally {
                sending = false;
            }
            boolean done = ok;
            SwingUtilities.invokeLater(() -> toast.accept(done ? "Sent: " + f.getName() : "Could not send " + f.getName()));
        }, "kindesk-desk-file");
        t.setDaemon(true);
        t.start();
    }

    void received(int from, byte kind, byte[] body, int off) {
        if (body.length < off + 4) return;
        int id = ByteBuffer.wrap(body, off, 4).getInt();
        String key = from + ":" + id;
        try {
            if (kind == Room.FL_OFFER && body.length >= off + 12 && incoming.size() < 8) {
                long size = ByteBuffer.wrap(body, off + 4, 8).getLong();
                if (size <= 0 || size > Room.MAX_FILE) return;
                String[] meta = new String(body, off + 12, body.length - off - 12, StandardCharsets.UTF_8).split("\t", 2);
                In in = new In();
                in.name = meta[0].replaceAll("[\\\\/:*?\"<>|]", "_");
                if (in.name.isEmpty() || in.name.startsWith(".")) in.name = "file" + in.name;
                in.size = size;
                in.file = File.createTempFile("kindesk-", ".part");
                in.file.deleteOnExit();
                in.out = new java.io.BufferedOutputStream(new FileOutputStream(in.file));
                incoming.put(key, in);
                SwingUtilities.invokeLater(() -> toast.accept(nameOf.apply(from) + " is sending you a file…"));
            } else if (kind == Room.FL_CHUNK) {
                In in = incoming.get(key);
                if (in == null || in.broken || body.length < off + 8) return;
                int at = ByteBuffer.wrap(body, off + 4, 4).getInt();
                int n = body.length - off - 8;
                if (at != in.got || in.got + n > in.size) {
                    in.broken = true;
                    return;
                }
                in.out.write(body, off + 8, n);
                in.got += n;
            } else if (kind == Room.FL_DONE || kind == Room.FL_CANCEL) {
                In in = incoming.remove(key);
                if (in == null) return;
                in.out.close();
                boolean whole = kind == Room.FL_DONE && !in.broken && in.got == in.size;
                SwingUtilities.invokeLater(() -> {
                    if (whole) offerSave(from, in);
                    else {
                        in.file.delete();
                        toast.accept(nameOf.apply(from) + "'s file did not arrive fully. Ask them to send it again.");
                    }
                });
            }
        } catch (IOException e) {
            In in = incoming.remove(key);
            if (in != null && in.file != null) in.file.delete();
        }
    }

    private void offerSave(int from, In in) {
        String n = in.name.toLowerCase(java.util.Locale.ROOT);
        boolean risky = n.endsWith(".exe") || n.endsWith(".msi") || n.endsWith(".bat") || n.endsWith(".cmd")
                || n.endsWith(".scr") || n.endsWith(".js") || n.endsWith(".vbs") || n.endsWith(".ps1") || n.endsWith(".apk");
        String msg = nameOf.apply(from) + " sent you a file:\n" + in.name + " (" + MeetingSizes.text(in.size) + ")"
                + (risky ? "\n\nCareful: this is a program file. Scammers send these to take over computers.\n"
                + "Delete it unless you asked for it." : "");
        Object[] opts = {risky ? "Save anyway" : "Save", "Delete"};
        int r = JOptionPane.showOptionDialog(frame, msg, "File received", JOptionPane.DEFAULT_OPTION,
                risky ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE, null, opts, opts[risky ? 1 : 0]);
        if (r != 0) {
            in.file.delete();
            return;
        }
        File dir = new File(System.getProperty("user.home"), "Downloads" + File.separator + "Kindesk");
        dir.mkdirs();
        JFileChooser fc = new JFileChooser(dir);
        fc.setSelectedFile(new File(dir, in.name));
        if (fc.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) {
            in.file.delete();
            return;
        }
        try {
            Files.move(in.file.toPath(), fc.getSelectedFile().toPath(), StandardCopyOption.REPLACE_EXISTING);
            toast.accept("Saved: " + fc.getSelectedFile().getName());
        } catch (IOException e) {
            JOptionPane.showMessageDialog(frame, "Could not save the file: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ class quiz

    private int quizId = -1;
    private String[] options;
    private int myAnswer = -1;
    private int correctChosen = -1; // host: the right answer
    private JDialog dialog;
    private int answered;

    void startQuiz() {
        JTextField q = new JTextField(28);
        JTextField[] o = new JTextField[4];
        JPanel p = new JPanel(new GridLayout(0, 1, 4, 4));
        p.add(new JLabel("Question"));
        p.add(q);
        String[] letters = {"A", "B", "C", "D"};
        for (int i = 0; i < 4; i++) {
            o[i] = new JTextField();
            p.add(new JLabel("Answer " + letters[i] + (i >= 2 ? " (optional)" : "")));
            p.add(o[i]);
        }
        javax.swing.JComboBox<String> right = new javax.swing.JComboBox<>(letters);
        p.add(new JLabel("Right answer"));
        p.add(right);
        JTextField secs = new JTextField("20");
        p.add(new JLabel("Seconds to answer"));
        p.add(secs);
        if (JOptionPane.showConfirmDialog(frame, p, "Class quiz", JOptionPane.OK_CANCEL_OPTION)
                != JOptionPane.OK_OPTION) return;
        List<String> answers = new ArrayList<>();
        int correct = -1;
        for (int i = 0; i < 4; i++) {
            String t = o[i].getText().trim();
            if (t.isEmpty()) continue;
            if (i == right.getSelectedIndex()) correct = answers.size();
            answers.add(t.replace('\t', ' '));
        }
        if (q.getText().trim().isEmpty() || answers.size() < 2 || correct < 0) {
            JOptionPane.showMessageDialog(frame, "Write a question, at least 2 answers, and pick a right answer that "
                    + "is not empty.");
            return;
        }
        int seconds = 20;
        try {
            seconds = Math.max(5, Math.min(120, Integer.parseInt(secs.getText().trim())));
        } catch (RuntimeException ignored) {
            // 20.
        }
        StringBuilder text = new StringBuilder(q.getText().trim().replace('\t', ' '));
        for (String a : answers) text.append('\t').append(a);
        byte[] t = text.toString().getBytes(StandardCharsets.UTF_8);
        quizId = new java.util.Random().nextInt(Integer.MAX_VALUE);
        correctChosen = correct;
        answered = 0;
        client.sendQuiz(ByteBuffer.allocate(6 + t.length).put(Room.QZ_START).putInt(quizId).put((byte) seconds).put(t)
                .array());
    }

    void quizMessage(byte[] b) {
        ByteBuffer bb = ByteBuffer.wrap(b);
        byte kind = bb.get();
        int id = bb.getInt();
        if (kind == Room.QZ_START && b.length > 6) {
            bb.get();
            String[] parts = new String(b, 6, b.length - 6, StandardCharsets.UTF_8).split("\t", -1);
            if (parts.length < 3) return;
            if (id != quizId) correctChosen = -1;
            quizId = id;
            options = Arrays.copyOfRange(parts, 1, parts.length);
            myAnswer = -1;
            SwingUtilities.invokeLater(() -> showQuestion(parts[0]));
        } else if (kind == Room.QZ_ANSWER && id == quizId && b.length >= 9) {
            answered = bb.getInt();
            SwingUtilities.invokeLater(() -> {
                if (dialog != null && dialog.isVisible()) dialog.setTitle("Class quiz · answered: " + answered);
            });
        } else if (kind == Room.QZ_RESULT && id == quizId && b.length >= 7) {
            int correct = bb.get() & 0xFF;
            int n = bb.get() & 0xFF;
            if (b.length < 7 + 4 * n) return;
            int[] counts = new int[n];
            for (int i = 0; i < n; i++) counts[i] = bb.getInt();
            String board = new String(b, 7 + 4 * n, b.length - 7 - 4 * n, StandardCharsets.UTF_8);
            SwingUtilities.invokeLater(() -> showResult(correct, counts, board));
        }
    }

    private void showQuestion(String question) {
        if (dialog != null) dialog.dispose();
        dialog = new JDialog(frame, correctChosen >= 0 ? "Class quiz · answered: 0" : "Class quiz", false);
        JPanel p = new JPanel(new GridLayout(0, 1, 8, 8));
        p.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        JLabel ql = new JLabel("<html><b>" + escape(question) + "</b></html>");
        ql.setFont(ql.getFont().deriveFont(Font.PLAIN, 17f));
        p.add(ql);
        String[] letters = {"A", "B", "C", "D"};
        Color[] colors = {new Color(0xE5484D), new Color(0x1F55B5), new Color(0xE2A400), new Color(0x13A89A)};
        for (int i = 0; i < options.length && i < 4; i++) {
            JButton btn = new JButton(letters[i] + ".  " + options[i]);
            btn.setBackground(colors[i]);
            btn.setForeground(Color.WHITE);
            btn.setFont(btn.getFont().deriveFont(Font.BOLD, 15f));
            final int which = i;
            if (correctChosen >= 0) {
                btn.setEnabled(false);
                if (i == correctChosen) btn.setText(btn.getText() + "  ✓");
            } else {
                btn.addActionListener(e -> {
                    if (myAnswer >= 0) return;
                    myAnswer = which;
                    client.sendQuiz(ByteBuffer.allocate(6).put(Room.QZ_ANSWER).putInt(quizId).put((byte) which).array());
                    dialog.setTitle("Answer sent: " + letters[which] + " · wait for the result");
                });
            }
            p.add(btn);
        }
        if (correctChosen >= 0) {
            JButton show = new JButton("Show the answer");
            show.addActionListener(e -> client.sendQuiz(ByteBuffer.allocate(6).put(Room.QZ_END).putInt(quizId)
                    .put((byte) correctChosen).array()));
            p.add(show);
        }
        dialog.setContentPane(p);
        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    private void showResult(int correct, int[] counts, String board) {
        if (dialog != null) dialog.dispose();
        String[] letters = {"A", "B", "C", "D"};
        StringBuilder t = new StringBuilder("<html>");
        if (options != null && correct < options.length) {
            t.append("<b>Right answer: ").append(letters[correct]).append(". ").append(escape(options[correct]))
                    .append("</b><br><br>");
        }
        if (correctChosen < 0) {
            t.append(myAnswer < 0 ? "You did not answer." : myAnswer == correct ? "✅ You got it right!" : "❌ Not this time.")
                    .append("<br><br>");
        }
        for (int i = 0; i < counts.length; i++) t.append(letters[i]).append(": ").append(counts[i]).append("<br>");
        if (!board.trim().isEmpty()) {
            t.append("<br><b>Top scores</b><br>");
            int rank = 1;
            for (String line : board.split("\n")) {
                String[] f = line.split("\t");
                if (f.length == 2) t.append(rank++).append(". ").append(escape(f[0])).append(" — ").append(f[1]).append("<br>");
            }
        }
        JOptionPane.showMessageDialog(frame, t.append("</html>").toString(), "Quiz results",
                JOptionPane.INFORMATION_MESSAGE);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Small helper so file sizes read the same on Windows and phones. */
    static final class MeetingSizes {
        static String text(long b) {
            if (b < 1024 * 1024) return Math.max(1, b / 1024) + " KB";
            return String.format(java.util.Locale.ROOT, "%.1f MB", b / 1048576.0);
        }
    }
}
