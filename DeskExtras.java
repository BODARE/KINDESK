package app.kindesk;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

/** The extra meeting panels on Windows: chat, people with host controls, polls and the whiteboard. */
final class DeskExtras {

    private DeskExtras() {
    }

    /** What the panels need to know about the meeting. Always called on the Swing thread. */
    interface Meeting {
        RoomClient client();

        int myId();

        Map<Integer, Room.Person> people();

        int flags();

        boolean iAmMod();

        boolean iAmHost();

        List<Room.Waiting> waiting();
    }

    private static final Color SOFT_TEXT = new Color(0xC9C5E8);
    private static final Color PANEL = new Color(0x1D1942);

    private static JLabel text(String s, int style, int size, Color c) {
        return DeskApp.label(s, style, size, c);
    }

    private static JButton small(String s) {
        JButton b = DeskApp.button(s, new Color(0x3A3578), DeskApp.PAPER);
        b.setFont(DeskApp.font(Font.BOLD, 12));
        b.setMargin(new java.awt.Insets(2, 8, 2, 8));
        return b;
    }

    // ------------------------------------------------------------------ side panel: chat + people

    static final class SidePanel extends JPanel {
        private final Meeting m;
        private final JTabbedPane tabs = new JTabbedPane();

        private final JTextArea log = new JTextArea();
        private final JComboBox<Item> to = new JComboBox<>();
        private final JTextField input = new JTextField();
        private final JButton send = DeskApp.button("Send", DeskApp.VIOLET, DeskApp.PAPER);
        private final JLabel chatNote = text(" ", Font.PLAIN, 12, DeskApp.TEAL);

        private final JPanel peopleBox = new JPanel();
        private boolean refreshing;

        SidePanel(Meeting m) {
            super(new BorderLayout());
            this.m = m;
            setBackground(DeskApp.INK);
            setPreferredSize(new Dimension(420, 100));
            setBorder(new EmptyBorder(0, 0, 8, 12));

            // Chat tab
            JPanel chat = new JPanel(new BorderLayout(0, 8));
            chat.setBackground(PANEL);
            chat.setBorder(new EmptyBorder(10, 10, 10, 10));
            log.setEditable(false);
            log.setLineWrap(true);
            log.setWrapStyleWord(true);
            log.setBackground(DeskApp.INK_2);
            log.setForeground(DeskApp.PAPER);
            log.setFont(DeskApp.font(Font.PLAIN, 13));
            log.setBorder(new EmptyBorder(6, 8, 6, 8));
            JScrollPane sp = new JScrollPane(log);
            sp.setBorder(BorderFactory.createEmptyBorder());
            chat.add(sp, BorderLayout.CENTER);
            JPanel bottom = new JPanel();
            bottom.setOpaque(false);
            bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
            JPanel toRow = new JPanel(new BorderLayout(6, 0));
            toRow.setOpaque(false);
            toRow.add(text("To:", Font.BOLD, 12, SOFT_TEXT), BorderLayout.WEST);
            toRow.add(to, BorderLayout.CENTER);
            JPanel sendRow = new JPanel(new BorderLayout(6, 0));
            sendRow.setOpaque(false);
            sendRow.add(input, BorderLayout.CENTER);
            sendRow.add(send, BorderLayout.EAST);
            bottom.add(chatNote);
            bottom.add(Box.createVerticalStrut(4));
            bottom.add(toRow);
            bottom.add(Box.createVerticalStrut(6));
            bottom.add(sendRow);
            chat.add(bottom, BorderLayout.SOUTH);
            send.addActionListener(e -> sendChat());
            input.addActionListener(e -> sendChat());
            tabs.addTab("Chat", chat);

            // People tab
            peopleBox.setLayout(new BoxLayout(peopleBox, BoxLayout.Y_AXIS));
            peopleBox.setBackground(PANEL);
            peopleBox.setBorder(new EmptyBorder(10, 10, 10, 10));
            JScrollPane ps = new JScrollPane(peopleBox);
            ps.setBorder(BorderFactory.createEmptyBorder());
            ps.getVerticalScrollBar().setUnitIncrement(16);
            ps.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            tabs.addTab("People", ps);
            tabs.setFont(DeskApp.font(Font.BOLD, 13));

            add(tabs, BorderLayout.CENTER);
            refresh();
        }

        void showTab(int index) {
            tabs.setSelectedIndex(index);
        }

        int selectedTab() {
            return tabs.getSelectedIndex();
        }

        void addChat(int fromId, int targetId, String body) {
            Room.Person from = m.people().get(fromId);
            String who = fromId == m.myId() ? "You" : from != null ? from.name : "Someone";
            String line;
            if (targetId < 0) {
                line = who + ": " + body;
            } else if (fromId == m.myId()) {
                Room.Person t = m.people().get(targetId);
                line = "You to " + (t != null ? t.name : "someone") + " (private): " + body;
            } else {
                line = who + " (private to you): " + body;
            }
            log.append(line + "\n\n");
            log.setCaretPosition(log.getDocument().getLength());
        }

        private void sendChat() {
            String t = input.getText().trim();
            if (t.isEmpty()) return;
            Item item = (Item) to.getSelectedItem();
            m.client().sendChat(item == null ? -1 : item.id, t);
            input.setText("");
        }

        /** Rebuilds the chat recipient list and the people list from the latest meeting state. */
        void refresh() {
            refreshing = true;
            try {
                // chat recipients
                Item before = (Item) to.getSelectedItem();
                to.removeAllItems();
                to.addItem(new Item(-1, "Everyone"));
                Item keep = null;
                for (Room.Person p : m.people().values()) {
                    if (p.id == m.myId()) continue;
                    Item it = new Item(p.id, p.name + " (private)");
                    to.addItem(it);
                    if (before != null && before.id == p.id) keep = it;
                }
                if (keep != null) to.setSelectedItem(keep);
                boolean blocked = (m.flags() & Room.F_CHAT_LOCKED) != 0 && !m.iAmMod();
                input.setEnabled(!blocked);
                send.setEnabled(!blocked);
                chatNote.setText(blocked ? "The host turned chat off for participants."
                        : (m.flags() & Room.F_CHAT_LOCKED) != 0 ? "Chat is limited to the host and co-hosts." : " ");
                buildPeople();
            } finally {
                refreshing = false;
            }
        }

        private void buildPeople() {
            peopleBox.removeAll();
            boolean mod = m.iAmMod();
            int n = m.people().size();
            peopleBox.add(left(text(n == 1 ? "1 person" : n + " people", Font.BOLD, 14, DeskApp.PAPER)));
            peopleBox.add(Box.createVerticalStrut(8));

            if (mod) {
                peopleBox.add(check("Lock meeting (nobody new can join)", Room.F_LOCKED, Room.HC_LOCK));
                peopleBox.add(check("Waiting room (approve people)", Room.F_WAITING_ROOM, Room.HC_WAITING));
                peopleBox.add(check("Only host can chat", Room.F_CHAT_LOCKED, Room.HC_CHAT_LOCK));
                peopleBox.add(check("Only host can share or draw", Room.F_SHARE_LOCKED, Room.HC_SHARE_LOCK));
                JPanel row = flow();
                JButton muteAll = small("Mute all");
                muteAll.addActionListener(e -> m.client().hostCommand(Room.HC_MUTE_ALL, 0, false));
                JButton lower = small("Lower all hands");
                lower.addActionListener(e -> m.client().hostCommand(Room.HC_LOWER_HANDS, 0, false));
                row.add(muteAll);
                row.add(lower);
                peopleBox.add(row);

                List<Room.Waiting> waiting = m.waiting();
                if (!waiting.isEmpty()) {
                    peopleBox.add(Box.createVerticalStrut(8));
                    peopleBox.add(left(text("Waiting to join (" + waiting.size() + ")", Font.BOLD, 13, DeskApp.TEAL)));
                    for (Room.Waiting w : waiting) {
                        peopleBox.add(left(text(w.name, Font.PLAIN, 13, DeskApp.PAPER)));
                        JPanel r = flow();
                        JButton ok = small("Admit");
                        ok.addActionListener(e -> m.client().hostCommand(Room.HC_ADMIT, w.id, false));
                        JButton no = small("Deny");
                        no.addActionListener(e -> m.client().hostCommand(Room.HC_DENY, w.id, false));
                        r.add(ok);
                        r.add(no);
                        peopleBox.add(r);
                    }
                    JPanel all = flow();
                    JButton admitAll = small("Admit all");
                    admitAll.addActionListener(e -> m.client().hostCommand(Room.HC_ADMIT_ALL, 0, false));
                    all.add(admitAll);
                    peopleBox.add(all);
                }
                peopleBox.add(Box.createVerticalStrut(8));
            }

            for (Room.Person p : m.people().values()) {
                StringBuilder s = new StringBuilder(p.name);
                if (p.id == m.myId()) s.append(" (you)");
                if (!p.role().isEmpty()) s.append(" · ").append(p.role());
                if (p.hand) s.append(" · hand raised");
                s.append(p.micOn ? " · mic on" : " · muted");
                if (p.cameraOn) s.append(" · camera");
                if (p.sharing) s.append(" · sharing");
                peopleBox.add(left(text(s.toString(), Font.PLAIN, 13, p.hand ? DeskApp.TEAL : DeskApp.PAPER)));
                boolean other = p.id != m.myId();
                if (mod && other && !p.host) {
                    JPanel r = flow();
                    if (p.micOn) {
                        JButton b = small("Mute");
                        b.addActionListener(e -> m.client().hostCommand(Room.HC_MUTE, p.id, false));
                        r.add(b);
                    }
                    if (p.sharing) {
                        JButton b = small("Stop share");
                        b.addActionListener(e -> m.client().hostCommand(Room.HC_STOP_SHARE, p.id, false));
                        r.add(b);
                    }
                    if (m.iAmHost()) {
                        boolean web = (m.flags() & Room.F_WEBINAR) != 0;
                        JButton b = small(web ? (p.cohost ? "Back to audience" : "Make panelist") : p.cohost ? "Remove co-host" : "Make co-host");
                        b.addActionListener(e -> m.client().hostCommand(Room.HC_COHOST, p.id, !p.cohost));
                        r.add(b);
                    }
                    if (!p.cohost || m.iAmHost()) {
                        JButton b = small("Remove");
                        b.addActionListener(e -> m.client().hostCommand(Room.HC_REMOVE, p.id, false));
                        r.add(b);
                    }
                    peopleBox.add(r);
                }
                peopleBox.add(Box.createVerticalStrut(6));
            }
            peopleBox.add(Box.createVerticalGlue());
            peopleBox.revalidate();
            peopleBox.repaint();
        }

        private JCheckBox check(String label, int flag, byte cmd) {
            JCheckBox c = new JCheckBox(label, (m.flags() & flag) != 0);
            c.setOpaque(false);
            c.setForeground(DeskApp.PAPER);
            c.setFont(DeskApp.font(Font.PLAIN, 13));
            c.setAlignmentX(LEFT_ALIGNMENT);
            c.addActionListener(e -> {
                if (!refreshing) m.client().hostCommand(cmd, 0, c.isSelected());
            });
            return c;
        }

        private static JPanel flow() {
            JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
            p.setOpaque(false);
            p.setAlignmentX(LEFT_ALIGNMENT);
            return p;
        }

        private static JComponent left(JComponent c) {
            JPanel p = flow();
            p.add(c);
            return p;
        }
    }

    private static final class Item {
        final int id;
        final String label;

        Item(int id, String label) {
            this.id = id;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    // ------------------------------------------------------------------ polls

    /** The host types a question and up to six answers. */
    static void showCreatePoll(Frame owner, Meeting m) {
        JDialog d = new JDialog(owner, "New poll", true);
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(new EmptyBorder(14, 16, 14, 16));
        JTextField q = new JTextField(28);
        body.add(new JLabel("Question"));
        body.add(q);
        List<JTextField> options = new ArrayList<>();
        for (int i = 1; i <= Room.MAX_POLL_OPTIONS; i++) {
            JTextField f = new JTextField(28);
            options.add(f);
            body.add(Box.createVerticalStrut(6));
            body.add(new JLabel("Answer " + i + (i <= 2 ? "" : " (optional)")));
            body.add(f);
        }
        JButton start = DeskApp.button("Start poll", DeskApp.VIOLET, DeskApp.PAPER);
        start.addActionListener(e -> {
            List<String> filled = new ArrayList<>();
            for (JTextField f : options) {
                if (!f.getText().trim().isEmpty()) filled.add(f.getText().trim());
            }
            if (q.getText().trim().isEmpty() || filled.size() < 2) {
                javax.swing.JOptionPane.showMessageDialog(d, "Type a question and at least two answers.");
                return;
            }
            m.client().startPoll(q.getText().trim(), filled);
            d.dispose();
        });
        body.add(Box.createVerticalStrut(10));
        body.add(start);
        d.setContentPane(body);
        d.pack();
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }

    /** Everyone sees the running poll here: vote while it is open, then the results. */
    static final class PollWindow extends JDialog {
        private final Meeting m;
        private final Map<Integer, Integer> myVotes = new java.util.HashMap<>();
        private Room.Poll poll;

        PollWindow(Frame owner, Meeting m) {
            super(owner, "Poll", false);
            this.m = m;
            setDefaultCloseOperation(HIDE_ON_CLOSE);
            setSize(380, 340);
            setLocationRelativeTo(owner);
        }

        /** Returns true when this poll is one the person has not seen yet (so it should pop up). */
        boolean update(Room.Poll p) {
            boolean fresh = p != null && (poll == null || poll.id != p.id);
            poll = p;
            JPanel body = new JPanel();
            body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
            body.setBorder(new EmptyBorder(14, 16, 14, 16));
            if (p == null) {
                body.add(new JLabel("No poll is running."));
            } else {
                JLabel q = new JLabel("<html><b>" + escape(p.question) + "</b></html>");
                q.setAlignmentX(LEFT_ALIGNMENT);
                body.add(q);
                body.add(Box.createVerticalStrut(10));
                Integer mine = myVotes.get(p.id);
                if (p.open && mine == null) {
                    ButtonGroup g = new ButtonGroup();
                    List<JRadioButton> radios = new ArrayList<>();
                    for (String o : p.options) {
                        JRadioButton r = new JRadioButton(o);
                        g.add(r);
                        radios.add(r);
                        r.setAlignmentX(LEFT_ALIGNMENT);
                        body.add(r);
                    }
                    JButton vote = DeskApp.button("Vote", DeskApp.VIOLET, DeskApp.PAPER);
                    vote.addActionListener(e -> {
                        for (int i = 0; i < radios.size(); i++) {
                            if (radios.get(i).isSelected()) {
                                myVotes.put(p.id, i);
                                m.client().votePoll(p.id, i);
                                update(poll);
                                return;
                            }
                        }
                    });
                    body.add(Box.createVerticalStrut(10));
                    body.add(vote);
                } else {
                    int total = Math.max(1, p.total());
                    for (int i = 0; i < p.options.length; i++) {
                        int pct = Math.round(100f * p.counts[i] / total);
                        JLabel l = new JLabel(p.options[i] + (mine != null && mine == i ? "  (your vote)" : "")
                                + ": " + p.counts[i] + " (" + pct + "%)");
                        l.setAlignmentX(LEFT_ALIGNMENT);
                        body.add(l);
                        javax.swing.JProgressBar bar = new javax.swing.JProgressBar(0, 100);
                        bar.setValue(pct);
                        bar.setAlignmentX(LEFT_ALIGNMENT);
                        body.add(bar);
                        body.add(Box.createVerticalStrut(6));
                    }
                    body.add(new JLabel(p.open ? p.total() + " votes so far" : "Poll ended · " + p.total() + " votes"));
                }
                if (p.open && m.iAmMod()) {
                    JButton end = DeskApp.button("End poll", DeskApp.RED, DeskApp.PAPER);
                    end.addActionListener(e -> m.client().hostCommand(Room.HC_POLL_END, 0, false));
                    body.add(Box.createVerticalStrut(10));
                    body.add(end);
                }
            }
            setContentPane(body);
            revalidate();
            repaint();
            return fresh;
        }

        private static String escape(String s) {
            return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }

    // ------------------------------------------------------------------ whiteboard

    static final class Board extends JDialog {
        private final Meeting m;
        private final List<Room.Stroke> strokes = new ArrayList<>();
        private final List<Float> current = new ArrayList<>();
        private final Canvas canvas = new Canvas();
        private int color = 0xFF14112E;
        private float width = 0.004f;
        private final JLabel note = text(" ", Font.PLAIN, 12, DeskApp.TEAL);

        Board(Frame owner, Meeting m) {
            super(owner, "Kindesk whiteboard", false);
            this.m = m;
            setSize(900, 620);
            setLocationRelativeTo(owner);
            JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
            top.setBackground(DeskApp.INK);
            int[] colors = {0xFF14112E, 0xFFD93A3A, 0xFF2B6CF0, 0xFF1E9E5A, 0xFFF29D1E};
            for (int c : colors) {
                JButton b = new JButton();
                b.setBackground(new Color(c));
                b.setPreferredSize(new Dimension(28, 28));
                b.setBorder(BorderFactory.createLineBorder(DeskApp.PAPER, 2));
                b.setOpaque(true);
                b.addActionListener(e -> color = c);
                top.add(b);
            }
            JButton thin = small("Thin");
            thin.addActionListener(e -> width = 0.002f);
            JButton mid = small("Medium");
            mid.addActionListener(e -> width = 0.004f);
            JButton thick = small("Thick");
            thick.addActionListener(e -> width = 0.010f);
            top.add(thin);
            top.add(mid);
            top.add(thick);
            JButton clear = small("Clear for everyone");
            clear.addActionListener(e -> m.client().hostCommand(Room.HC_WB_CLEAR, 0, false));
            top.add(clear);
            top.add(note);
            getContentPane().setLayout(new BorderLayout());
            getContentPane().add(top, BorderLayout.NORTH);
            getContentPane().add(canvas, BorderLayout.CENTER);
            refreshRules();
            m.client().requestBoard();
        }

        /** Called when the host changes who may draw, or when roles change. */
        void refreshRules() {
            boolean locked = locked();
            note.setText(locked ? "The host limited drawing to the host and co-hosts." : "Draw with your mouse.");
            for (java.awt.Component c : ((JPanel) getContentPane().getComponent(0)).getComponents()) {
                if (c instanceof JButton && ((JButton) c).getText().startsWith("Clear")) c.setVisible(m.iAmMod());
            }
        }

        private boolean locked() {
            return (m.flags() & Room.F_SHARE_LOCKED) != 0 && !m.iAmMod();
        }

        /** Fetches the whole drawing again (used when the window is opened after being hidden). */
        void resync() {
            strokes.clear();
            canvas.repaint();
            m.client().requestBoard();
        }

        void add(Room.Stroke s) {
            strokes.add(s);
            canvas.repaint();
        }

        void clear() {
            strokes.clear();
            canvas.repaint();
        }

        private final class Canvas extends JComponent {
            Canvas() {
                MouseAdapter ma = new MouseAdapter() {
                    @Override
                    public void mousePressed(MouseEvent e) {
                        if (locked()) return;
                        current.clear();
                        addPoint(e);
                    }

                    @Override
                    public void mouseDragged(MouseEvent e) {
                        if (locked() || current.isEmpty()) return;
                        addPoint(e);
                        repaint();
                    }

                    @Override
                    public void mouseReleased(MouseEvent e) {
                        if (current.size() < 2) {
                            current.clear();
                            return;
                        }
                        float[] pts = new float[current.size()];
                        for (int i = 0; i < pts.length; i++) pts[i] = current.get(i);
                        if (pts.length == 2) pts = new float[]{pts[0], pts[1], pts[0], pts[1]};
                        // Long lines go out in pieces that share an end point.
                        int per = Room.MAX_STROKE_POINTS * 2;
                        for (int start = 0; start < pts.length - 2; start += per - 2) {
                            int end = Math.min(pts.length, start + per);
                            float[] piece = java.util.Arrays.copyOfRange(pts, start, end);
                            strokes.add(new Room.Stroke(m.myId(), color | 0xFF000000, width, piece));
                            m.client().sendStroke(color, width, piece);
                        }
                        current.clear();
                        repaint();
                    }
                };
                addMouseListener(ma);
                addMouseMotionListener(ma);
            }

            private java.awt.Rectangle board() {
                int w = getWidth() - 24;
                int h = getHeight() - 24;
                int bw = Math.min(w, h * 16 / 9);
                int bh = bw * 9 / 16;
                return new java.awt.Rectangle((getWidth() - bw) / 2, (getHeight() - bh) / 2, bw, bh);
            }

            private void addPoint(MouseEvent e) {
                java.awt.Rectangle r = board();
                if (r.width <= 0 || r.height <= 0) return;
                float x = Room.clamp01((e.getX() - r.x) / (float) r.width);
                float y = Room.clamp01((e.getY() - r.y) / (float) r.height);
                int n = current.size();
                if (n >= 2) {
                    float dx = (x - current.get(n - 2)) * r.width;
                    float dy = (y - current.get(n - 1)) * r.height;
                    if (dx * dx + dy * dy < 4) return; // skip points closer than 2 pixels
                }
                current.add(x);
                current.add(y);
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(DeskApp.INK);
                g.fillRect(0, 0, getWidth(), getHeight());
                java.awt.Rectangle r = board();
                g.setColor(Color.WHITE);
                g.fill(new RoundRectangle2D.Float(r.x, r.y, r.width, r.height, 12, 12));
                g.setClip(r);
                for (Room.Stroke s : strokes) draw(g, r, s.points, s.color, s.width);
                if (current.size() >= 2) {
                    float[] pts = new float[current.size()];
                    for (int i = 0; i < pts.length; i++) pts[i] = current.get(i);
                    draw(g, r, pts, color | 0xFF000000, width);
                }
                g.dispose();
            }

            private void draw(Graphics2D g, java.awt.Rectangle r, float[] pts, int argb, float w) {
                g.setColor(new Color(argb, true));
                g.setStroke(new BasicStroke(Math.max(1.5f, w * r.width), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D.Float path = new Path2D.Float();
                path.moveTo(r.x + pts[0] * r.width, r.y + pts[1] * r.height);
                for (int i = 2; i + 1 < pts.length; i += 2) {
                    path.lineTo(r.x + pts[i] * r.width, r.y + pts[i + 1] * r.height);
                }
                if (pts.length == 4 && pts[0] == pts[2] && pts[1] == pts[3]) {
                    path.lineTo(r.x + pts[0] * r.width + 0.1f, r.y + pts[1] * r.height); // a dot
                }
                g.draw(path);
            }
        }
    }

    static Frame frameOf(Window w) {
        return w instanceof Frame ? (Frame) w : (Frame) SwingUtilities.getWindowAncestor(w);
    }
}
