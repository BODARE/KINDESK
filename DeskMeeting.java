package app.kindesk;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;

/**
 * The meeting window: everyone's screens in a grid (the dashboard), voice, screen sharing,
 * and remote control of other Windows computers in the room (only after they click Allow).
 */
final class DeskMeeting extends JFrame implements RoomClient.Listener {

    private final String myName;
    private final String code;
    private final RoomHub hub; // null when joining someone else's meeting
    private final RoomClient client;
    private final DeskShare share = new DeskShare();
    private final DeskAudio audio = new DeskAudio();
    private final DeskControl control = new DeskControl();

    private volatile int myId = -1;
    private final Map<Integer, Room.Person> people = new LinkedHashMap<>();
    private final Map<Integer, BufferedImage> screens = new ConcurrentHashMap<>();
    private final Map<Integer, BufferedImage> cameras = new ConcurrentHashMap<>();
    private final String server;
    private final JLabel internetLabel = DeskApp.label(" ", Font.PLAIN, 12, new Color(0xC9C5E8));
    private final Set<Integer> controlling = ConcurrentHashMap.newKeySet();
    private final Map<Integer, Tile> tiles = new LinkedHashMap<>();
    private volatile int peopleCount = 1;
    private boolean leaving;
    private int focusId = -1;

    // meeting extras: chat, people, hands, reactions, views, polls, whiteboard
    private final DeskExtras.Meeting facade;
    private final DeskExtras.SidePanel side;
    private final JPanel sideHolder = new JPanel(new BorderLayout());
    private volatile int flags;
    // Recording, captions and breakout rooms
    private DeskRecorder recorder;
    private final JButton recordButton = DeskApp.button("Record", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton notesButton = DeskApp.button("Notes", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton webinarButton = DeskApp.button("Webinar", DeskApp.INK_2, DeskApp.PAPER);
    /** Webinar: how many people only watch (they are not in the people list). */
    private volatile int attendeeCount;
    private final JButton captionsButton = DeskApp.button("Captions: on", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton breakoutButton = DeskApp.button("Breakout rooms", DeskApp.INK_2, DeskApp.PAPER);
    private final JLabel recLabel = DeskApp.label(" ", Font.BOLD, 13, DeskApp.RED);
    private final JLabel roomLabel = DeskApp.label("", Font.BOLD, 13, DeskApp.TEAL);
    private final JLabel captionLabel = DeskApp.label(" ", Font.PLAIN, 16, DeskApp.PAPER);
    private final Map<Integer, String[]> captions = new LinkedHashMap<>(); // person -> {text, time}
    private boolean showCaptions = true;
    private DeskBreakout breakoutWindow;
    private int myRoom;
    private Room.Poll poll;
    private List<Room.Waiting> waitList = new ArrayList<>();
    private volatile Set<Integer> speaking = new HashSet<>();
    private int featuredSpeaker = -1;
    private int viewMode; // 0 gallery, 1 speaker, 2 side by side
    private boolean handUp;
    private boolean sideOpen;
    private int unreadChat;
    private DeskExtras.Board board;
    private DeskExtras.PollWindow pollWindow;
    private long lastBoardToast;
    private boolean fullScreen;
    private volatile long lastMouse = System.currentTimeMillis();
    private JPanel bottomPanel;
    private final JLabel reactionLabel = DeskApp.label(" ", Font.BOLD, 18, DeskApp.PAPER);
    private final JButton chatButton = DeskApp.button("Chat", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton peopleButton = DeskApp.button("People", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton handButton = DeskApp.button("Raise hand", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton reactButton = DeskApp.button("React", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton viewButton = DeskApp.button("View: Gallery", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton aiButton = DeskApp.button("AI", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton boardButton = DeskApp.button("Whiteboard", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton pollButton = DeskApp.button("Poll", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton fullButton = DeskApp.button("Full screen", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton fileButton = DeskApp.button("Send file", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton quizButton = DeskApp.button("Class quiz", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton drawButton = DeskApp.button("Draw", DeskApp.INK_2, DeskApp.PAPER);
    private DeskTools tools;

    private final JPanel grid = new JPanel();
    private final CardLayout cards = new CardLayout();
    private final JPanel center = new JPanel(cards);
    private final Tile focusTile = new Tile(-1, true);
    private final JLabel focusTitle = DeskApp.label("", Font.BOLD, 16, DeskApp.PAPER);
    private final JButton controlButton = DeskApp.button("Request control", DeskApp.VIOLET, DeskApp.PAPER);
    private final JLabel countLabel = DeskApp.label("Connecting…", Font.PLAIN, 13, new Color(0xC9C5E8));
    private final JLabel toast = DeskApp.label(" ", Font.PLAIN, 13, DeskApp.TEAL);
    private final JButton micButton = DeskApp.button("Mic off", DeskApp.INK_2, DeskApp.PAPER);
    private final JButton shareButton = DeskApp.button("Share screen", DeskApp.VIOLET, DeskApp.PAPER);
    private long lastMoveSent;

    /**
     * @param host   host address on the same Wi-Fi, or null to join through the internet server
     * @param server internet server address (for joining, or for a host that allows internet joining), or null
     */
    /** This person's meeting history (on this computer only). */
    private volatile MeetingLog log;

    DeskMeeting(String name, String host, String code, RoomHub hub, boolean shareNow, String server) {
        super("Kindesk meeting");
        this.myName = Room.cleanName(name);
        this.code = code;
        this.hub = hub;
        this.server = server;
        this.client = new RoomClient(this);
        this.tools = new DeskTools(this, client, id -> {
            Room.Person p;
            synchronized (people) {
                p = people.get(id);
            }
            return p == null ? "Someone" : p.name;
        }, this::showToast);
        this.facade = new Facade();
        this.side = new DeskExtras.SidePanel(facade);
        setIconImages(DeskApp.logoIcons());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                askToLeave();
            }
        });
        setSize(1180, 760);
        setMinimumSize(new Dimension(760, 520));
        setLocationRelativeTo(null);
        buildUi();
        audio.startSpeaker();
        if (host == null) {
            showToast("Joining… the first time can take up to a minute.");
            client.connectViaInternet(server, code, myName, Room.KIND_WINDOWS);
        } else {
            client.connect(host, Room.PORT, code, myName, Room.KIND_WINDOWS);
        }
        if (hub != null && server != null && !server.trim().isEmpty()) openToInternet();
        if (shareNow) {
            Timer t = new Timer(1200, e -> {
                if (!share.isRunning()) toggleShare();
            });
            t.setRepeats(false);
            t.start();
        }
        new Timer(250, e -> {
            repaintSpeaking();
            if (!captions.isEmpty()) renderCaptions(); // let old captions fade away
        }).start();
    }

    // ------------------------------------------------------------------ layout

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(DeskApp.INK);

        // Header
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setBackground(DeskApp.INK);
        header.setBorder(new EmptyBorder(12, 16, 12, 16));
        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        brand.setOpaque(false);
        brand.add(new DeskApp.Logo(30));
        brand.add(DeskApp.label("Kindesk meeting", Font.BOLD, 17, DeskApp.PAPER));
        brand.add(countLabel);
        brand.add(recLabel);
        brand.add(roomLabel);
        header.add(brand, BorderLayout.WEST);
        reactionLabel.setHorizontalAlignment(JLabel.CENTER);
        header.add(reactionLabel, BorderLayout.CENTER);
        if (hub != null) {
            String addr = String.join("  or  ", Net.localAddresses());
            if (addr.isEmpty()) addr = "connect to Wi-Fi";
            JPanel info = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
            info.setOpaque(false);
            info.add(internetLabel);
            info.add(DeskApp.label("Code: " + code, Font.BOLD, 15, DeskApp.TEAL));
            JButton copy = DeskApp.button("Copy invite link", DeskApp.VIOLET, DeskApp.PAPER);
            final String invite = server != null && !server.trim().isEmpty()
                    ? Room.inviteText(server, code)
                    : "Join my Kindesk meeting. Address: " + addr + "  Code: " + code;
            copy.addActionListener(e -> {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(invite), null);
                showToast("Invite link copied. Paste it in WhatsApp, email or chat.");
            });
            info.add(copy);
            header.add(info, BorderLayout.EAST);
        }
        root.add(header, BorderLayout.NORTH);

        // Grid (dashboard)
        grid.setBackground(DeskApp.INK);
        grid.setBorder(new EmptyBorder(8, 12, 8, 12));
        center.add(grid, "grid");

        // Focus (one screen big, with remote control)
        JPanel focus = new JPanel(new BorderLayout());
        focus.setBackground(DeskApp.INK);
        JPanel focusBar = new JPanel(new BorderLayout(10, 0));
        focusBar.setOpaque(false);
        focusBar.setBorder(new EmptyBorder(4, 12, 8, 12));
        JButton back = DeskApp.button("Back to all screens", DeskApp.INK_2, DeskApp.PAPER);
        back.addActionListener(e -> showGrid());
        focusBar.add(back, BorderLayout.WEST);
        focusTitle.setBorder(new EmptyBorder(0, 8, 0, 0));
        focusBar.add(focusTitle, BorderLayout.CENTER);
        controlButton.addActionListener(e -> onControlButton());
        JPanel focusRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        focusRight.setOpaque(false);
        drawButton.setToolTipText("Draw or show \"tap here\" on this screen. Everyone sees it. Right-click clears.");
        drawButton.addActionListener(e -> {
            tools.drawing = !tools.drawing;
            drawButton.setText(tools.drawing ? "Drawing: click to stop" : "Draw");
            drawButton.setBackground(tools.drawing ? DeskApp.RED : DeskApp.INK_2);
        });
        drawButton.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e) && focusId >= 0) {
                    tools.clear(focusId);
                    focusTile.repaint();
                }
            }
        });
        focusRight.add(drawButton);
        focusRight.add(controlButton);
        focusBar.add(focusRight, BorderLayout.EAST);
        focus.add(focusBar, BorderLayout.NORTH);
        focusTile.setBorder(new EmptyBorder(0, 12, 8, 12));
        installRemoteInput(focusTile);
        focus.add(focusTile, BorderLayout.CENTER);
        center.add(focus, "focus");
        root.add(center, BorderLayout.CENTER);

        // Bottom bar
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBackground(DeskApp.INK);
        bottom.setBorder(new EmptyBorder(10, 16, 14, 16));
        JPanel buttons = new JPanel();
        buttons.setOpaque(false);
        buttons.setLayout(new javax.swing.BoxLayout(buttons, javax.swing.BoxLayout.Y_AXIS));
        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        row1.setOpaque(false);
        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        row2.setOpaque(false);
        micButton.addActionListener(e -> toggleMic());
        shareButton.addActionListener(e -> toggleShare());
        chatButton.addActionListener(e -> toggleSide(0));
        peopleButton.addActionListener(e -> toggleSide(1));
        handButton.addActionListener(e -> toggleHand());
        reactButton.addActionListener(e -> showReactMenu(reactButton));
        viewButton.addActionListener(e -> showViewMenu(viewButton));
        aiButton.setToolTipText("AI minutes and questions about this meeting");
        aiButton.addActionListener(e -> {
            MeetingLog l = log;
            DeskAi.meetingMenu(this, l == null ? null : l.notesText());
        });
        boardButton.addActionListener(e -> openBoard());
        pollButton.addActionListener(e -> pollPressed());
        fullButton.addActionListener(e -> toggleFullScreen());
        recordButton.addActionListener(e -> toggleRecording());
        notesButton.addActionListener(e -> toggleNotes());
        webinarButton.addActionListener(e -> toggleWebinar());
        captionsButton.addActionListener(e -> {
            showCaptions = !showCaptions;
            if (!showCaptions) captionLabel.setText(" ");
            updateExtraButtons();
        });
        breakoutButton.addActionListener(e -> openBreakout());
        fileButton.addActionListener(e -> tools.pickAndSend(people, myId));
        quizButton.addActionListener(e -> tools.startQuiz());
        JButton leave = DeskApp.button(hub != null ? "End meeting" : "Leave", DeskApp.RED, DeskApp.PAPER);
        leave.addActionListener(e -> askToLeave());
        row1.add(micButton);
        row1.add(shareButton);
        row1.add(chatButton);
        row1.add(peopleButton);
        row1.add(handButton);
        row1.add(reactButton);
        row1.add(fileButton);
        row2.add(viewButton);
        row2.add(aiButton);
        row2.add(boardButton);
        row2.add(pollButton);
        row2.add(captionsButton);
        row2.add(recordButton);
        row2.add(notesButton);
        row2.add(webinarButton);
        row2.add(breakoutButton);
        row2.add(quizButton);
        row2.add(fullButton);
        row2.add(leave);
        fleetHost = hub != null && hub.isFleet();
        if (fleetHost) {
            setTitle("Kindesk Fleet");
            buttons.add(fleetRow());
            fleetInfo.setHorizontalAlignment(JLabel.CENTER);
            fleetInfo.setAlignmentX(java.awt.Component.CENTER_ALIGNMENT);
            buttons.add(fleetInfo);
            buttons.add(javax.swing.Box.createVerticalStrut(8));
        }
        buttons.add(row1);
        buttons.add(javax.swing.Box.createVerticalStrut(8));
        buttons.add(row2);
        bottom.add(buttons, BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        captionLabel.setHorizontalAlignment(JLabel.CENTER);
        captionLabel.setBorder(new EmptyBorder(6, 0, 0, 0));
        south.add(captionLabel, BorderLayout.NORTH);
        south.add(toast, BorderLayout.SOUTH);
        bottom.add(south, BorderLayout.SOUTH);
        toast.setHorizontalAlignment(JLabel.CENTER);
        toast.setBorder(new EmptyBorder(8, 0, 0, 0));
        root.add(bottom, BorderLayout.SOUTH);
        bottomPanel = bottom;
        sideHolder.setOpaque(false);
        sideHolder.add(side, BorderLayout.CENTER);
        sideHolder.setVisible(false);
        root.add(sideHolder, BorderLayout.EAST);

        // F11 toggles full screen; Escape leaves it. Moving the mouse shows the toolbar again.
        javax.swing.JRootPane rp = getRootPane();
        rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(javax.swing.KeyStroke.getKeyStroke("F11"), "kdFull");
        rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(javax.swing.KeyStroke.getKeyStroke("ESCAPE"), "kdEsc");
        rp.getActionMap().put("kdFull", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                toggleFullScreen();
            }
        });
        rp.getActionMap().put("kdEsc", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (fullScreen) toggleFullScreen();
            }
        });
        Toolkit.getDefaultToolkit().addAWTEventListener(ev -> lastMouse = System.currentTimeMillis(),
                java.awt.AWTEvent.MOUSE_MOTION_EVENT_MASK);

        setContentPane(root);
        rebuildGrid();
    }

    private void rebuildGrid() {
        grid.removeAll();
        List<Integer> ids = new ArrayList<>();
        for (Room.Person p : people.values()) {
            if (Room.breakoutCount(flags) == 0 || p.room == myRoom) ids.add(p.id); // in breakout rooms: only my room
        }
        if (ids.isEmpty()) ids.add(-1);
        int hidden = 0;
        if (ids.size() > MAX_TILES) {
            // Big meeting: people sharing, on camera or talking first; the rest are listed under People.
            ids.sort((a, b) -> Integer.compare(tileScore(b), tileScore(a)));
            hidden = ids.size() - MAX_TILES;
            ids = new ArrayList<>(ids.subList(0, MAX_TILES));
        }
        Map<Integer, Tile> keep = new LinkedHashMap<>();
        for (int id : ids) {
            Tile t = tiles.get(id);
            if (t == null) t = new Tile(id, false);
            keep.put(id, t);
        }
        tiles.clear();
        tiles.putAll(keep);
        int n = ids.size();
        int big = viewMode == 0 || n < 2 ? -1 : featuredId(ids);
        if (big < 0 || !tiles.containsKey(big)) {
            // Gallery: everyone the same size.
            int cols = (int) Math.ceil(Math.sqrt(n));
            int rows = (int) Math.ceil(n / (double) cols);
            grid.setLayout(new GridLayout(rows, cols, 12, 12));
            for (int id : ids) grid.add(tiles.get(id));
        } else {
            // Speaker view (talker big, others in a row) or side by side (shared screen big, others in a column).
            JPanel strip = new JPanel(viewMode == 1 ? new GridLayout(1, n - 1, 10, 10) : new GridLayout(n - 1, 1, 10, 10));
            strip.setOpaque(false);
            for (int id : ids) {
                if (id != big) strip.add(tiles.get(id));
            }
            grid.setLayout(new BorderLayout(10, 10));
            grid.add(tiles.get(big), BorderLayout.CENTER);
            if (viewMode == 1) {
                strip.setPreferredSize(new Dimension(0, 150));
                grid.add(strip, BorderLayout.SOUTH);
            } else {
                strip.setPreferredSize(new Dimension(260, 0));
                grid.add(strip, BorderLayout.EAST);
            }
        }
        countLabel.setText(people.isEmpty() ? "Connecting…"
                : webinar() ? people.size() + (people.size() == 1 ? " speaker · " : " speakers · ") + attendeeCount + " watching"
                : (people.size() == 1 ? "1 person" : people.size() + " people") + (hidden > 0 ? " (" + hidden + " not shown)" : ""));
        grid.revalidate();
        grid.repaint();
        updateFocusBar();
    }

    /** Tiles drawn at once in a big meeting. */
    private static final int MAX_TILES = 25;

    private int tileScore(int id) {
        Room.Person p = people.get(id);
        if (p == null) return 0;
        return (p.sharing ? 8 : 0) + (p.cameraOn ? 4 : 0) + (speaking.contains(id) ? 2 : 0) + (p.host ? 1 : 0);
    }

    /** Who gets the big picture in speaker view (the talker) or side by side (whoever shares a screen). */
    private int featuredId(List<Integer> ids) {
        if (viewMode == 2) {
            for (int id : ids) {
                Room.Person p = people.get(id);
                if (p != null && p.sharing) return id;
            }
        }
        if (featuredSpeaker >= 0 && ids.contains(featuredSpeaker)) return featuredSpeaker;
        for (int id : ids) {
            if (id != myId) return id;
        }
        return ids.get(0);
    }

    private void showGrid() {
        focusId = -1;
        cards.show(center, "grid");
    }

    private void showFocus(int id) {
        if (!people.containsKey(id)) return;
        focusId = id;
        focusTile.personId = id;
        updateFocusBar();
        cards.show(center, "focus");
        focusTile.requestFocusInWindow();
        focusTile.repaint();
    }

    private void updateFocusBar() {
        if (focusId < 0) return;
        Room.Person p = people.get(focusId);
        if (p == null) {
            showGrid();
            return;
        }
        boolean me = p.id == myId;
        boolean inControl = controlling.contains(p.id);
        focusTitle.setText(p.name + (me ? " (you)" : "")
                + (inControl ? "  ·  You are controlling this computer: use your mouse and keyboard here" : ""));
        controlButton.setVisible(!me && (Room.KIND_WINDOWS.equals(p.kind) || p.isPhone()));
        controlButton.setText(inControl ? "Stop control" : "Request control");
        controlButton.setBackground(inControl ? DeskApp.RED : DeskApp.VIOLET);
        focusTile.setCursor(inControl ? Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR) : Cursor.getDefaultCursor());
        focusTile.repaint();
    }

    private void showToast(String text) {
        toast.setText(text);
        Timer t = new Timer(5000, e -> {
            if (text.equals(toast.getText())) toast.setText(" ");
        });
        t.setRepeats(false);
        t.start();
    }

    private void repaintSpeaking() {
        for (Tile t : tiles.values()) t.repaint();
        if (focusId >= 0) focusTile.repaint();
        if (audio.isMicOn()) micButton.setText("Mic on " + "|".repeat(Math.max(1, audio.micLevel() / 12)));
        if (bottomPanel != null) {
            boolean hide = fullScreen && System.currentTimeMillis() - lastMouse > 3000;
            if (bottomPanel.isVisible() == hide) {
                bottomPanel.setVisible(!hide);
                revalidate();
            }
        }
    }

    /** Lets people on other networks join with just the code. Runs in the background. */
    private void openToInternet() {
        internetLabel.setText("Connecting to the Kindesk server…");
        hub.keepOpenToInternet(server, new RoomHub.RelayStatus() {
            @Override
            public void onRelayClosed(String reason) {
                SwingUtilities.invokeLater(() -> {
                    if (leaving) return;
                    internetLabel.setText("Reconnecting to the Kindesk server…");
                    internetLabel.setForeground(java.awt.Color.GRAY);
                });
            }

            @Override
            public void onRelayReady() {
                SwingUtilities.invokeLater(() -> {
                    if (leaving) return;
                    internetLabel.setText("Ready · anyone with the link or code can join");
                    internetLabel.setForeground(DeskApp.TEAL);
                });
            }
        });
    }

    // ------------------------------------------------------------------ buttons

    private boolean webinar() {
        return (flags & Room.F_WEBINAR) != 0;
    }

    /** Webinar attendees watch; they ask to speak by raising a hand or sending a question. */
    private boolean blockedAsAttendee() {
        if (!webinar() || facade.iAmMod()) return false;
        showToast("In this webinar only the speakers talk and share. Raise your hand or send a question in Chat.");
        return true;
    }

    private void toggleNotes() {
        MeetingLog l = log;
        if (l == null) return;
        if (l.notesOn()) {
            l.notes(false);
            client.setNotes(false);
            showToast("Notes stopped. They are saved in History when the meeting ends.");
        } else {
            int r = JOptionPane.showConfirmDialog(this,
                    "This computer will note what people say (from live captions) and the public chat,\n"
                            + "and make a short summary: topics, decisions, action items and questions.\n\n"
                            + "Everything stays on this computer and goes into History. Everyone sees NOTES.\n"
                            + "Private messages are never noted.",
                    "Take meeting notes?", JOptionPane.OK_CANCEL_OPTION);
            if (r != JOptionPane.OK_OPTION) return;
            l.notes(true);
            client.setNotes(true);
        }
        updateExtraButtons();
    }

    private void toggleWebinar() {
        if (webinar()) {
            client.setWebinar(false);
            return;
        }
        int r = JOptionPane.showConfirmDialog(this,
                "For big audiences (up to 1,000 people).\n\nOnly you and panelists (co-hosts) talk, share and show cameras.\n"
                        + "Everyone else watches, raises hands and sends questions that only you and the panelists see.\n"
                        + "Make someone a panelist from People.",
                "Turn on webinar mode?", JOptionPane.OK_CANCEL_OPTION);
        if (r == JOptionPane.OK_OPTION) client.setWebinar(true);
    }

    private void toggleMic() {
        if (myId < 0) return;
        if (!audio.isMicOn() && blockedAsAttendee()) return;
        if (audio.isMicOn()) {
            audio.setMic(false, null);
            micButton.setText("Mic off");
            micButton.setBackground(DeskApp.INK_2);
        } else {
            if (!audio.setMic(true, client::sendAudio)) {
                showToast("No microphone found on this computer.");
                return;
            }
            micButton.setText("Mic on");
            micButton.setBackground(DeskApp.TEAL);
            showToast("Tip: use headphones to avoid echo.");
        }
        client.sendState(share.isRunning(), audio.isMicOn(), false);
    }

    private void toggleShare() {
        if (myId < 0) return;
        if (share.isRunning()) {
            stopSharing();
            return;
        }
        if (blockedAsAttendee()) return;
        try {
            share.start(() -> peopleCount, (preview, jpeg) -> {
                watchSecureScreen(preview);
                screens.put(myId, preview);
                client.sendScreen(jpeg);
                SwingUtilities.invokeLater(() -> repaintPerson(myId));
            });
        } catch (Exception e) {
            showToast("Could not capture this screen.");
            return;
        }
        shareButton.setText("Stop sharing");
        shareButton.setBackground(DeskApp.RED);
        client.sendState(true, audio.isMicOn(), false);
        showToast("Everyone in the meeting can now see your screen.");
    }

    private void stopSharing() {
        share.stop();
        screens.remove(myId);
        shareButton.setText("Share screen");
        shareButton.setBackground(DeskApp.VIOLET);
        client.sendState(false, audio.isMicOn(), false);
        if (control.isControlled()) stopBeingControlled();
        repaintPerson(myId);
    }

    private void onControlButton() {
        if (focusId < 0) return;
        int target = focusId;
        if (controlling.contains(target)) {
            controlling.remove(target);
            client.endControl(target);
            updateFocusBar();
            return;
        }
        Room.Person p = people.get(target);
        if (p == null) return;
        client.requestControl(target);
        showToast("Asked " + p.name + " for control. Waiting for them to click Allow…");
    }

    private void stopBeingControlled() {
        int c = control.controllerId();
        control.end();
        if (c >= 0) client.endControl(c);
        showToast("Remote control stopped.");
    }

    private void askToLeave() {
        if (leaving) return;
        String msg = hub != null
                ? "End the meeting for everyone?"
                : "Leave this meeting?";
        int r = JOptionPane.showConfirmDialog(this, msg, "Kindesk", JOptionPane.YES_NO_OPTION);
        if (r == JOptionPane.YES_OPTION) leave();
    }

    private void endLog() {
        MeetingLog l = log;
        log = null;
        if (l != null) l.end();
    }

    private void leave() {
        leaving = true;
        endLog();
        if (recorder != null) stopRecording(true);
        share.stop();
        audio.stop();
        control.end();
        client.leave();
        if (hub != null) hub.stop();
        dispose();
        new DeskApp.StartWindow(myName).setVisible(true);
    }

    // ------------------------------------------------------------------ remote input (I control someone)

    private void installRemoteInput(Tile tile) {
        tile.setFocusable(true);
        tile.setFocusTraversalKeysEnabled(false);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                tile.requestFocusInWindow();
                if (draw(Room.IN_DOWN, e)) return;
                sendMouse(Room.IN_DOWN, e, buttonCode(e));
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (draw(Room.IN_UP, e)) return;
                sendMouse(Room.IN_UP, e, buttonCode(e));
            }

            private boolean draw(int action, MouseEvent e) {
                if (!tools.drawing || focusId < 0) return false;
                tools.mouse(focusId, action, focusTile.toScreen(e.getX(), e.getY()), e.getX(), e.getY());
                focusTile.repaint();
                return true;
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                if (tools.drawing) {
                    if ((e.getModifiersEx() & MouseEvent.BUTTON1_DOWN_MASK) != 0) draw(Room.IN_MOVE, e);
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - lastMoveSent < 30) return;
                lastMoveSent = now;
                sendMouse(Room.IN_MOVE, e, 0);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                mouseMoved(e);
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                if (!controlling.contains(focusId)) return;
                sendIn(new Room.Input(Room.IN_WHEEL, 0, 0, e.getWheelRotation()), false);
            }
        };
        tile.addMouseListener(mouse);
        tile.addMouseMotionListener(mouse);
        tile.addMouseWheelListener(mouse);
        tile.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (!controlling.contains(focusId)) return;
                sendIn(new Room.Input(Room.IN_KEY_DOWN, 0, 0, e.getKeyCode()), false);
                e.consume();
            }

            @Override
            public void keyTyped(KeyEvent e) {
                // A phone takes typed characters (its keyboard is on the screen, not keys).
                Room.Person p = people.get(focusId);
                if (!controlling.contains(focusId) || p == null || !p.isPhone()) return;
                char ch = e.getKeyChar();
                if (ch >= 32 && ch != KeyEvent.CHAR_UNDEFINED && ch != 127) {
                    sendIn(new Room.Input(Room.IN_CHAR, 0, 0, ch), false);
                }
                e.consume();
            }

            @Override
            public void keyReleased(KeyEvent e) {
                if (!controlling.contains(focusId)) return;
                sendIn(new Room.Input(Room.IN_KEY_UP, 0, 0, e.getKeyCode()), false);
                e.consume();
            }
        });
    }

    private static int buttonCode(MouseEvent e) {
        if (SwingUtilities.isRightMouseButton(e)) return 3;
        if (SwingUtilities.isMiddleMouseButton(e)) return 4; // 2 means "a Fleet copy" on phones
        return 1;
    }

    private void sendMouse(byte action, MouseEvent e, int button) {
        if (focusId < 0 || !controlling.contains(focusId)) return;
        float[] p = focusTile.toScreen(e.getX(), e.getY());
        if (p == null) return;
        sendIn(new Room.Input(action, p[0], p[1], button), true);
    }

    // ------------------------------------------------------------------ Kindesk Fleet (this PC controls many)

    private boolean fleetHost;
    private volatile boolean mirrorAll;
    private final JLabel fleetInfo = DeskApp.label(" ", Font.PLAIN, 12, DeskApp.TEAL);

    /** Sends to the screen in focus and, with "Copy to all" on, the same to every other device I control. */
    private void sendIn(Room.Input in, boolean mouse) {
        client.sendInput(focusId, in);
        if (!mirrorAll) return;
        for (Integer id : controlling) {
            if (id == focusId) continue;
            Room.Person p = people.get(id);
            boolean phone = p != null && p.isPhone();
            if (phone && (in.action == Room.IN_KEY_DOWN || in.action == Room.IN_KEY_UP)) continue; // phones take chars
            Room.Person lead = people.get(focusId);
            if (phone && mouse && lead != null && lead.isPhone()) continue; // phone to phones: copied by button name
            if (!phone && in.action == Room.IN_CHAR) continue; // computers take the keys themselves
            // code 2 tells a phone "a Fleet copy"; computers read it as a left click too
            client.sendInput(id, mouse && phone ? new Room.Input(in.action, in.x, in.y, 2) : in);
        }
    }

    private void fleetAll(String op, String arg) {
        if (controlling.isEmpty()) {
            showToast("No device has allowed control yet. Click \"Ask all to allow\" first.");
            return;
        }
        for (Integer id : controlling) client.sendFleetCommand(id, op, arg);
        fleetInfo.setText("Sent to " + controlling.size() + " device(s): " + op + (arg.isEmpty() ? "" : " \"" + arg + "\""));
    }

    private JPanel fleetRow() {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        row.setOpaque(false);
        JButton ask = DeskApp.button("Ask all to allow", DeskApp.VIOLET, DeskApp.PAPER);
        ask.addActionListener(e -> {
            int n = 0;
            for (Integer id : new java.util.ArrayList<>(people.keySet())) {
                if (id == myId || controlling.contains(id)) continue;
                client.requestControl(id);
                n++;
            }
            fleetInfo.setText(n == 0 ? "Everyone here already allows control." : "Asked " + n + " device(s). Each one clicks Allow.");
        });
        JButton mirror = DeskApp.button("Copy my clicks to all: Off", DeskApp.INK_2, DeskApp.PAPER);
        mirror.setToolTipText("Best when the devices are the same model. Otherwise use the buttons on the right.");
        mirror.addActionListener(e -> {
            mirrorAll = !mirrorAll;
            mirror.setText("Copy my clicks to all: " + (mirrorAll ? "On" : "Off"));
            mirror.setBackground(mirrorAll ? DeskApp.TEAL : DeskApp.INK_2);
            mirror.setForeground(mirrorAll ? DeskApp.INK : DeskApp.PAPER);
        });
        JButton link = DeskApp.button("Open link", DeskApp.INK_2, DeskApp.PAPER);
        link.addActionListener(e -> {
            String u = JOptionPane.showInputDialog(this, "Website to open on every device:", "https://");
            if (u != null && u.trim().length() > 8) fleetAll("url", u.trim());
        });
        JButton type = DeskApp.button("Type", DeskApp.INK_2, DeskApp.PAPER);
        type.addActionListener(e -> {
            String t = JOptionPane.showInputDialog(this, "Text to type on every device (into the box that is open):");
            if (t != null && !t.isEmpty()) fleetAll("type", t);
        });
        JButton tap = DeskApp.button("Tap a button by name", DeskApp.INK_2, DeskApp.PAPER);
        tap.addActionListener(e -> {
            String t = JOptionPane.showInputDialog(this, "Button name to tap on every device (as written on it, e.g. Next):");
            if (t != null && !t.trim().isEmpty()) fleetAll("click", t.trim());
        });
        JButton app = DeskApp.button("Open program", DeskApp.INK_2, DeskApp.PAPER);
        app.setToolTipText("On computers: chrome, notepad, Word…");
        app.addActionListener(e -> {
            String t = JOptionPane.showInputDialog(this, "Program to open on every computer (e.g. chrome, notepad):");
            if (t != null && !t.trim().isEmpty()) fleetAll("pcapp", t.trim());
        });
        JButton home = DeskApp.button("Home", DeskApp.INK_2, DeskApp.PAPER);
        home.addActionListener(e -> fleetAll("home", ""));
        JButton back = DeskApp.button("Back", DeskApp.INK_2, DeskApp.PAPER);
        back.addActionListener(e -> fleetAll("back", ""));
        JButton up = DeskApp.button("Scroll \u2191", DeskApp.INK_2, DeskApp.PAPER);
        up.addActionListener(e -> fleetAll("scroll", "up"));
        JButton down = DeskApp.button("Scroll \u2193", DeskApp.INK_2, DeskApp.PAPER);
        down.addActionListener(e -> fleetAll("scroll", "down"));
        JButton teach = DeskApp.button("Teach mode", DeskApp.INK_2, DeskApp.PAPER);
        boolean[] teaching = {false};
        teach.addActionListener(e -> {
            teaching[0] = !teaching[0];
            fleetAll("teach", teaching[0] ? "on" : "off");
            teach.setText(teaching[0] ? "Stop teaching" : "Teach mode");
        });
        for (JButton b : new JButton[] {ask, mirror, link, type, tap, app, home, back, up, down, teach}) row.add(b);
        return row;
    }

    // ------------------------------------------------------------------ room events (background thread)

    @Override
    public void onJoined(int id) {
        if (log == null) log = MeetingLog.start(DeskApp.dataFolder(), code, hub != null);
        SwingUtilities.invokeLater(() -> {
            myId = id;
            client.sendState(share.isRunning(), audio.isMicOn(), false);
            showToast(hub != null
                    ? "Meeting created. Click \"Copy invite link\" and send it to the people who should join."
                    : "You joined the meeting.");
        });
    }

    @Override
    public void onRoster(List<Room.Person> list) {
        MeetingLog l = log;
        if (l != null) l.roster(list);
        SwingUtilities.invokeLater(() -> {
            Map<Integer, Room.Person> before = new LinkedHashMap<>(people);
            people.clear();
            for (Room.Person p : list) people.put(p.id, p);
            peopleCount = people.size();
            for (Integer gone : before.keySet()) {
                if (!people.containsKey(gone)) {
                    screens.remove(gone);
                    cameras.remove(gone);
                    audio.mixer.forget(gone);
                    controlling.remove(gone);
                }
            }
            for (Room.Person p : list) {
                if (!p.sharing && p.id != myId) screens.remove(p.id);
                if (!p.cameraOn) cameras.remove(p.id);
                if (!p.canBeControlled()) controlling.remove(p.id);
            }
            Room.Person me = people.get(myId);
            int newRoom = me != null ? me.room : 0;
            if (newRoom != myRoom) {
                myRoom = newRoom;
                showToast(newRoom == 0 ? "You are back in the main room." : "You are now in breakout room " + newRoom + ".");
            }
            roomLabel.setText(Room.breakoutCount(flags) == 0 ? "" : myRoom == 0 ? "· Main room" : "· Breakout room " + myRoom);
            rebuildGrid();
            if (breakoutWindow != null && breakoutWindow.isVisible()) breakoutWindow.refresh();
            handUp = me != null && me.hand;
            side.refresh();
            if (board != null) board.refreshRules();
            updateExtraButtons();
        });
    }

    @Override
    public void onScreen(int fromId, byte[] jpeg) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(jpeg));
            if (img == null) return;
            screens.put(fromId, img);
            SwingUtilities.invokeLater(() -> repaintPerson(fromId));
        } catch (Exception ignored) {
            // Damaged picture: skip.
        }
    }

    private void repaintPerson(int id) {
        Tile t = tiles.get(id);
        if (t != null) t.repaint();
        if (focusId == id) focusTile.repaint();
    }

    @Override
    public void onCamera(int fromId, byte[] jpeg) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(jpeg));
            if (img == null) return;
            cameras.put(fromId, img);
            SwingUtilities.invokeLater(() -> repaintPerson(fromId));
        } catch (Exception ignored) {
            // Damaged picture: skip.
        }
    }

    @Override
    public void onAudio(int fromId, byte[] pcm) {
        audio.mixer.add(fromId, pcm);
    }

    // Windows / macOS security screens (UAC Yes/No, lock screen, password prompts) are hidden from every app:
    // the picture turns black and clicks do nothing. Tell the helper instead of leaving them guessing.
    private int blackFrames;
    private boolean secureShown;
    private boolean workedCounted;

    private void watchSecureScreen(java.awt.image.BufferedImage preview) {
        int c = control.controllerId();
        if (c < 0) {
            blackFrames = 0;
            secureShown = false;
            return;
        }
        blackFrames = DeskPc.secureScreen(preview) ? blackFrames + 1 : 0;
        if (blackFrames >= 3 && !secureShown) {
            secureShown = true;
            DeskPc.count("c_secure");
            client.sendControlStatus(c, Room.CS_SECURE);
        } else if (blackFrames == 0 && secureShown) {
            secureShown = false;
            client.sendControlStatus(c, Room.CS_OK);
        }
    }

    /** Allow window: always on top (the owner is often in another app), Allow works after 3 seconds. */
    private boolean askAllow(String who) {
        setState(java.awt.Frame.NORMAL);
        toFront();
        javax.swing.JDialog d = new javax.swing.JDialog(this, "Kindesk: " + who + " asks to control this computer", true);
        d.setAlwaysOnTop(true);
        javax.swing.JPanel col = new javax.swing.JPanel(new java.awt.BorderLayout(0, 12));
        col.setBorder(javax.swing.BorderFactory.createEmptyBorder(18, 20, 14, 20));
        col.add(new javax.swing.JLabel("<html><div style='width:380px'><b style='font-size:14px'>" + who
                + " wants to use your mouse and keyboard.</b><br><br>Allow only people you know and trust. "
                + "<b>Banks, police, courier or telecom companies never ask for this.</b> If someone on a call asks "
                + "you to allow control, say no.<br><br>You can stop any time with the red Stop bar at the top of "
                + "your screen.</div></html>"), java.awt.BorderLayout.CENTER);
        javax.swing.JButton allow = new javax.swing.JButton("Allow (3)");
        javax.swing.JButton deny = new javax.swing.JButton("Don't allow");
        allow.setEnabled(false);
        boolean[] ok = {false};
        allow.addActionListener(e -> {
            ok[0] = true;
            d.dispose();
        });
        deny.addActionListener(e -> d.dispose());
        javax.swing.JPanel b = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT));
        b.add(deny);
        b.add(allow);
        col.add(b, java.awt.BorderLayout.SOUTH);
        d.setContentPane(col);
        d.pack();
        d.setLocationRelativeTo(this);
        int[] left = {3};
        javax.swing.Timer t = new javax.swing.Timer(1000, e -> {
            left[0]--;
            if (left[0] <= 0) {
                allow.setText("Allow");
                allow.setEnabled(true);
                ((javax.swing.Timer) e.getSource()).stop();
            } else {
                allow.setText("Allow (" + left[0] + ")");
            }
        });
        t.start();
        java.awt.Toolkit.getDefaultToolkit().beep();
        d.setVisible(true);
        t.stop();
        return ok[0];
    }

    @Override
    public void onControlRequest(int fromId) {
        SwingUtilities.invokeLater(() -> {
            Room.Person p = people.get(fromId);
            String who = p != null ? p.name : "Someone";
            DeskPc.count("c_ask");
            client.sendControlStatus(fromId, Room.CS_CHOOSING);
            if (!askAllow(who)) {
                DeskPc.count("c_refused");
                client.sendControlStatus(fromId, Room.CS_REFUSED);
                client.replyControl(fromId, false);
                return;
            }
            workedCounted = false;
            if (!share.isRunning()) toggleShare();
            if (!share.isRunning() || !control.allow(fromId, who, this::stopBeingControlled)) {
                client.replyControl(fromId, false);
                showToast("Could not turn on remote control on this computer.");
                return;
            }
            client.replyControl(fromId, true);
            client.sendControlStatus(fromId, Room.CS_OK);
            showToast(who + " is now controlling this computer.");
        });
    }

    @Override
    public void onControlReply(int targetId, boolean allowed) {
        SwingUtilities.invokeLater(() -> {
            Room.Person p = people.get(targetId);
            String who = p != null ? p.name : "The computer";
            if (allowed) {
                controlling.add(targetId);
                showFocus(targetId);
                showToast("You are controlling " + who + ". Click on their screen and type as normal.");
            } else {
                showToast(who + " did not allow control.");
            }
            updateFocusBar();
        });
    }

    @Override
    public void onInput(int fromId, Room.Input input) {
        control.apply(fromId, input);
        if (!workedCounted && fromId == control.controllerId()
                && (input.action == Room.IN_UP || input.action == Room.IN_CLICK)) {
            workedCounted = true;
            DeskPc.count("c_worked");
        }
    }

    /** This PC joined a Kindesk Fleet: share the screen, slowly while nobody controls it. */
    @Override
    public void onFleet(int gapMs) {
        DeskShare.fleetGap = Math.max(250, Math.min(gapMs, 5000));
        SwingUtilities.invokeLater(() -> {
            setTitle("Kindesk Fleet (this computer)");
            if (!share.isRunning()) toggleShare();
            showToast("You joined a Kindesk Fleet. The person running it can ask to control this computer; you click Allow.");
        });
    }

    /** A smart Fleet command from the person this owner allowed (checked again inside). */
    @Override
    public void onFleetCommand(int fromId, String op, String arg) {
        if ("teach".equals(op) || "doctor".equals(op)) return;
        DeskShare.fastUntil = System.currentTimeMillis() + 4000;
        Thread t = new Thread(() -> {
            String r = control.fleet(fromId, op, arg);
            if (!r.isEmpty()) client.sendFleetState(DeskPc.mac() ? "Mac" : "Windows", "", r);
        }, "kindesk-fleet-cmd");
        t.setDaemon(true);
        t.start();
    }

    /** On the Fleet controller: a phone tapped a button (smart copy) or could not find one. */
    @Override
    public void onFleetState(int fromId, String[] st) {
        if (!controlling.contains(fromId)) return;
        String ev = st.length > 2 ? st[2] : "";
        SwingUtilities.invokeLater(() -> {
            Room.Person p = people.get(fromId);
            String who = p != null ? p.name : "A device";
            if (ev.startsWith("miss:")) {
                fleetInfo.setText(who + " could not find \"" + ev.substring(5) + "\". Open the same screen there first.");
            } else if (ev.startsWith("tap:") && mirrorAll && fromId == focusId) {
                String label = ev.substring(4).trim();
                if (label.isEmpty()) return;
                for (Integer id : controlling) {
                    if (id != fromId) client.sendFleetCommand(id, "click", label);
                }
                fleetInfo.setText("Tapped \"" + label + "\" on all devices");
            }
        });
    }

    /** What the other phone or computer is doing while this computer asks to control it. */
    @Override
    public void onControlStatus(int fromId, byte state) {
        SwingUtilities.invokeLater(() -> {
            Room.Person p = people.get(fromId);
            String who = p != null ? p.name : "They";
            String m;
            switch (state) {
                case Room.CS_CHOOSING: m = who + " sees the Allow window now. Tell them to click Allow."; break;
                case Room.CS_SETUP: m = who + " is switching on Kindesk remote help in their phone's Settings (one time)."; break;
                case Room.CS_SHARING: m = who + " is starting screen sharing. Tell them to tap Start now."; break;
                case Room.CS_CALL: m = who + " is on a phone call. For safety, control works after the call."; break;
                case Room.CS_NO_SHARE: m = who + " did not start sharing. Ask again."; break;
                case Room.CS_REFUSED: m = who + " said no."; break;
                case Room.CS_AWAY: m = "Waiting for " + who + " to open Kindesk."; break;
                case Room.CS_STOPPED: m = "Clicks are not reaching " + who + "'s phone. Their phone stopped Kindesk remote help; they see the fix now."; break;
                case Room.CS_PRIVATE: m = "Private screen on " + who + "'s device (banking, UPI or password): control is paused."; break;
                case Room.CS_SECURE: m = who + "'s computer shows a security screen (Yes/No prompt, lock or password). Ask them to click Yes or unlock."; break;
                case Room.CS_OK: m = "You can control " + who + "'s screen again."; break;
                default: return;
            }
            showToast(m);
        });
    }

    @Override
    public void onControlEnded(int otherId) {
        SwingUtilities.invokeLater(() -> {
            if (control.controllerId() == otherId) {
                control.end();
                showToast("Remote control ended.");
            }
            if (controlling.remove(otherId)) {
                Room.Person p = people.get(otherId);
                showToast("Control of " + (p != null ? p.name : "that computer") + " ended.");
            }
            updateFocusBar();
        });
    }

    @Override
    public void onClosed(String reason) {
        SwingUtilities.invokeLater(() -> {
            if (leaving) return;
            leaving = true;
            endLog();
            if (recorder != null) stopRecording(true);
            share.stop();
            audio.stop();
            control.end();
            if (hub != null) hub.stop();
            JOptionPane.showMessageDialog(this, reason, "Kindesk", JOptionPane.INFORMATION_MESSAGE);
            dispose();
            new DeskApp.StartWindow(myName).setVisible(true);
        });
    }

    // ------------------------------------------------------------------ meeting extras

    private final class Facade implements DeskExtras.Meeting {
        @Override
        public RoomClient client() {
            return client;
        }

        @Override
        public int myId() {
            return myId;
        }

        @Override
        public Map<Integer, Room.Person> people() {
            return people;
        }

        @Override
        public int flags() {
            return flags;
        }

        @Override
        public boolean iAmMod() {
            Room.Person p = people.get(myId);
            return p != null && p.isMod();
        }

        @Override
        public boolean iAmHost() {
            Room.Person p = people.get(myId);
            return p != null && p.host;
        }

        @Override
        public List<Room.Waiting> waiting() {
            return waitList;
        }
    }

    private void toggleSide(int tab) {
        if (sideOpen && side.selectedTab() == tab) {
            sideOpen = false;
        } else {
            sideOpen = true;
            side.showTab(tab);
            if (tab == 0) unreadChat = 0;
        }
        sideHolder.setVisible(sideOpen);
        updateExtraButtons();
        revalidate();
        repaint();
    }

    private void toggleHand() {
        handUp = !handUp;
        client.setHand(handUp);
        updateExtraButtons();
    }

    private void showReactMenu(java.awt.Component anchor) {
        JPopupMenu menu = new JPopupMenu();
        for (int i = 0; i < Room.REACTIONS.length; i++) {
            final int index = i;
            JMenuItem item = new JMenuItem(Room.REACTIONS[i] + "  " + Room.REACTION_NAMES[i]);
            item.setFont(DeskApp.font(Font.PLAIN, 16));
            item.addActionListener(e -> client.sendReaction(index));
            menu.add(item);
        }
        menu.show(anchor, 0, -(Room.REACTIONS.length * 30 + 8));
    }

    private void showViewMenu(java.awt.Component anchor) {
        JPopupMenu menu = new JPopupMenu();
        String[] names = {"Gallery view (everyone)", "Speaker view (who is talking)", "Side by side (shared screen)"};
        for (int i = 0; i < names.length; i++) {
            final int mode = i;
            JMenuItem item = new JMenuItem(names[i] + (i == viewMode ? "  ✓" : ""));
            item.addActionListener(e -> setView(mode));
            menu.add(item);
        }
        menu.show(anchor, 0, -(names.length * 28 + 8));
    }

    private void setView(int mode) {
        viewMode = mode;
        showGrid();
        rebuildGrid();
        updateExtraButtons();
    }

    private void toggleFullScreen() {
        GraphicsDevice gd = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
        fullScreen = !fullScreen;
        lastMouse = System.currentTimeMillis();
        gd.setFullScreenWindow(fullScreen ? this : null);
        if (!fullScreen) bottomPanel.setVisible(true);
        updateExtraButtons();
        revalidate();
        repaint();
    }

    private void openBoard() {
        if (board == null) {
            board = new DeskExtras.Board(this, facade);
        } else {
            board.resync();
        }
        board.setVisible(true);
        board.toFront();
    }

    private void pollPressed() {
        if (facade.iAmMod() && (poll == null || !poll.open)) {
            DeskExtras.showCreatePoll(this, facade);
        } else {
            openPollWindow();
        }
    }

    private void openPollWindow() {
        if (pollWindow == null) pollWindow = new DeskExtras.PollWindow(this, facade);
        pollWindow.update(poll);
        pollWindow.setVisible(true);
        pollWindow.toFront();
    }

    // ------------------------------------------------------------------ recording

    /** Records this meeting window and what you hear to a video file on this computer. */
    private void toggleRecording() {
        if (recorder != null && recorder.isRunning()) {
            stopRecording(true);
            return;
        }
        int ok = JOptionPane.showConfirmDialog(this,
                "Record this meeting to a video file on this computer?\n\n"
                        + "Everyone in the meeting will see that it is being recorded.\n"
                        + "Only record people who agree to it.",
                "Record meeting", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) return;
        DeskRecorder r = new DeskRecorder(this::windowPicture,
                message -> SwingUtilities.invokeLater(() -> {
                    showToast(message);
                    stopRecording(false);
                }));
        try {
            r.start();
        } catch (Exception e) {
            showToast("Could not start recording: " + e.getMessage());
            return;
        }
        recorder = r;
        audio.heardTap = r::addHeard;
        audio.micTap = r::addMic;
        client.setRecording(true);
        updateExtraButtons();
    }

    private void stopRecording(boolean tellUser) {
        DeskRecorder r = recorder;
        if (r == null) return;
        audio.heardTap = null;
        audio.micTap = null;
        r.stop();
        recorder = null;
        client.setRecording(false);
        updateExtraButtons();
        if (tellUser && !r.files().isEmpty()) {
            Object[] options = {"Open folder", "OK"};
            int c = JOptionPane.showOptionDialog(this, "Recording saved:\n" + r.files().get(r.files().size() - 1),
                    "Recording saved", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options, options[1]);
            if (c == 0) {
                try {
                    java.awt.Desktop.getDesktop().open(r.folder());
                } catch (Exception ignored) {
                    // No file manager available.
                }
            }
        }
    }

    /** A picture of the meeting window as it is now (taken on the Swing thread). */
    private BufferedImage windowPicture() {
        final BufferedImage[] out = new BufferedImage[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                java.awt.Container c = getContentPane();
                int w = Math.max(2, c.getWidth());
                int h = Math.max(2, c.getHeight());
                double k = Math.min(1.0, 1280.0 / w);
                BufferedImage img = new BufferedImage(Math.max(2, (int) (w * k)), Math.max(2, (int) (h * k)),
                        BufferedImage.TYPE_INT_RGB);
                java.awt.Graphics2D g = img.createGraphics();
                g.scale(k, k);
                c.paint(g);
                g.dispose();
                out[0] = img;
            });
        } catch (Exception e) {
            return null;
        }
        return out[0];
    }

    // ------------------------------------------------------------------ captions and breakout rooms

    @Override
    public void onCaption(int fromId, boolean isFinal, String text) {
        MeetingLog ml = log;
        if (ml != null && isFinal) {
            Room.Person p = people.get(fromId);
            ml.said(p != null ? p.name : "Someone", text);
        }
        SwingUtilities.invokeLater(() -> {
            captions.put(fromId, new String[]{text, String.valueOf(System.currentTimeMillis())});
            renderCaptions();
        });
    }

    private void renderCaptions() {
        if (!showCaptions) return;
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder("<html><div style='text-align:center'>");
        int shown = 0;
        java.util.Iterator<Map.Entry<Integer, String[]>> it = captions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, String[]> e = it.next();
            if (now - Long.parseLong(e.getValue()[1]) > 6000) {
                it.remove();
                continue;
            }
            Room.Person p = people.get(e.getKey());
            String t = e.getValue()[0];
            if (t.length() > 140) t = "…" + t.substring(t.length() - 140);
            sb.append("<b>").append(escape(p != null ? p.name : "Someone")).append(":</b> ").append(escape(t)).append("<br>");
            shown++;
        }
        sb.append("</div></html>");
        captionLabel.setText(shown == 0 ? " " : sb.toString());
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void openBreakout() {
        if (breakoutWindow == null) {
            breakoutWindow = new DeskBreakout(this, new DeskBreakout.Meeting() {
                @Override
                public java.util.Collection<Room.Person> people() {
                    return people.values();
                }

                @Override
                public int myId() {
                    return myId;
                }

                @Override
                public int roomCount() {
                    return Room.breakoutCount(flags);
                }

                @Override
                public RoomClient client() {
                    return client;
                }
            });
        }
        breakoutWindow.refresh();
        breakoutWindow.setVisible(true);
        breakoutWindow.toFront();
    }

    private void updateExtraButtons() {
        chatButton.setText(unreadChat > 0 ? "Chat (" + unreadChat + ")" : "Chat");
        chatButton.setBackground(sideOpen && side.selectedTab() == 0 ? DeskApp.VIOLET : DeskApp.INK_2);
        String waiting = facade.iAmMod() && !waitList.isEmpty() ? " · " + waitList.size() + " waiting" : "";
        peopleButton.setText("People (" + people.size() + ")" + waiting);
        peopleButton.setBackground(sideOpen && side.selectedTab() == 1 ? DeskApp.VIOLET : DeskApp.INK_2);
        handButton.setText(handUp ? "Lower hand" : "Raise hand");
        handButton.setBackground(handUp ? DeskApp.TEAL : DeskApp.INK_2);
        handButton.setForeground(handUp ? DeskApp.INK : DeskApp.PAPER);
        viewButton.setText(viewMode == 0 ? "View: Gallery" : viewMode == 1 ? "View: Speaker" : "View: Side by side");
        fullButton.setText(fullScreen ? "Exit full screen" : "Full screen");
        pollButton.setText(poll != null && poll.open ? "Poll (open)" : "Poll");
        boolean mod = facade.iAmMod();
        recordButton.setVisible(mod || (recorder != null && recorder.isRunning()));
        boolean recording = recorder != null && recorder.isRunning();
        recordButton.setText(recording ? "Stop recording" : "Record");
        recordButton.setBackground(recording ? DeskApp.RED : DeskApp.INK_2);
        MeetingLog ml = log;
        boolean notesMine = ml != null && ml.notesOn();
        notesButton.setVisible(mod || notesMine);
        notesButton.setText(notesMine ? "Stop notes" : "Notes");
        notesButton.setBackground(notesMine ? DeskApp.TEAL : DeskApp.INK_2);
        notesButton.setForeground(notesMine ? DeskApp.INK : DeskApp.PAPER);
        Room.Person meP = people.get(myId);
        webinarButton.setVisible(meP != null && meP.host);
        webinarButton.setText(webinar() ? "End webinar" : "Webinar");
        webinarButton.setBackground(webinar() ? DeskApp.VIOLET : DeskApp.INK_2);
        breakoutButton.setVisible(mod && !webinar());
        quizButton.setVisible(mod);
        breakoutButton.setText(Room.breakoutCount(flags) > 0 ? "Breakout rooms (open)" : "Breakout rooms");
        captionsButton.setText(showCaptions ? "Captions: on" : "Captions: off");
    }

    private void showReaction(String text) {
        reactionLabel.setText(text);
        Timer t = new Timer(3000, e -> {
            if (text.equals(reactionLabel.getText())) reactionLabel.setText(" ");
        });
        t.setRepeats(false);
        t.start();
    }

    private static String clip(String text) {
        return text.length() > 60 ? text.substring(0, 60) + "…" : text;
    }

    @Override
    public void onChat(int fromId, int targetId, String text) {
        MeetingLog l = log;
        if (l != null) {
            l.chat();
            if (targetId < 0) {
                Room.Person p = people.get(fromId);
                l.chatLine(fromId == myId ? myName : p != null ? p.name : "Someone", text);
            }
        }
        if (targetId == Room.CHAT_BROADCAST) {
            SwingUtilities.invokeLater(() -> {
                Room.Person p = people.get(fromId);
                side.addChat(fromId, -1, "[To all rooms] " + text);
                showToast("Message from " + (p != null ? p.name : "the host") + " to all rooms: " + clip(text));
            });
            return;
        }
        SwingUtilities.invokeLater(() -> {
            side.addChat(fromId, targetId, text);
            if (fromId != myId && !(sideOpen && side.selectedTab() == 0)) {
                unreadChat++;
                Room.Person p = people.get(fromId);
                showToast((p != null ? p.name : "Someone") + ": " + clip(text));
                updateExtraButtons();
            }
        });
    }

    @Override
    public void onReaction(int fromId, int index) {
        SwingUtilities.invokeLater(() -> {
            Room.Person p = people.get(fromId);
            showReaction((fromId == myId ? "You" : p != null ? p.name : "Someone") + " · "
                    + Room.REACTION_NAMES[index] + " " + Room.REACTIONS[index]);
        });
    }

    @Override
    public void onRoomState(int f) {
        MeetingLog l = log;
        if (l != null) l.recording((f & Room.F_RECORDING) != 0);
        SwingUtilities.invokeLater(() -> {
            int old = flags;
            flags = f;
            if ((f & Room.F_RECORDING) != (old & Room.F_RECORDING)) {
                recLabel.setText((f & Room.F_RECORDING) != 0 ? "\u25CF REC" : " ");
                showToast((f & Room.F_RECORDING) != 0 ? "This meeting is being recorded." : "Recording stopped.");
            }
            if (Room.breakoutCount(f) != Room.breakoutCount(old)) {
                showToast(Room.breakoutCount(f) > 0 ? "Breakout rooms are open." : "Breakout rooms are closed.");
                roomLabel.setText(Room.breakoutCount(f) == 0 ? "" : myRoom == 0 ? "· Main room" : "· Breakout room " + myRoom);
                rebuildGrid();
                if (breakoutWindow != null && breakoutWindow.isVisible()) breakoutWindow.refresh();
            }
            if ((f & Room.F_WEBINAR) != (old & Room.F_WEBINAR)) {
                showToast((f & Room.F_WEBINAR) != 0 ? "This is now a webinar: the host and panelists speak, everyone else "
                        + "watches and can ask questions." : "Webinar ended: everyone can talk and share again.");
                if ((f & Room.F_WEBINAR) != 0 && !facade.iAmMod()) {
                    if (audio.isMicOn()) toggleMic();
                    if (share.isRunning()) stopSharing();
                }
            }
            if ((f & Room.F_NOTES) != (old & Room.F_NOTES)) {
                showToast((f & Room.F_NOTES) != 0 ? "The host is taking meeting notes (captions and public chat)."
                        : "Meeting notes stopped.");
            }
            recLabel.setText(((f & Room.F_RECORDING) != 0 ? "\u25CF REC  " : "")
                    + ((f & Room.F_WEBINAR) != 0 ? "WEBINAR  " : "") + ((f & Room.F_NOTES) != 0 ? "NOTES" : "") + " ");
            updateExtraButtons();
            rebuildGrid();
            if ((f & Room.F_LOCKED) != (old & Room.F_LOCKED)) {
                showToast((f & Room.F_LOCKED) != 0 ? "The meeting is locked: nobody new can join." : "The meeting is unlocked.");
            }
            if ((f & Room.F_CHAT_LOCKED) != (old & Room.F_CHAT_LOCKED) && !facade.iAmMod()) {
                showToast((f & Room.F_CHAT_LOCKED) != 0 ? "The host turned chat off." : "Chat is on again.");
            }
            if ((f & Room.F_SHARE_LOCKED) != (old & Room.F_SHARE_LOCKED) && !facade.iAmMod()) {
                showToast((f & Room.F_SHARE_LOCKED) != 0 ? "Only the host can share or draw now." : "Everyone can share and draw again.");
            }
            side.refresh();
            if (board != null) board.refreshRules();
        });
    }

    @Override
    public void onSpeaking(Set<Integer> ids) {
        SwingUtilities.invokeLater(() -> {
            speaking = ids;
            Set<Integer> others = new HashSet<>(ids);
            others.remove(myId);
            if (!others.isEmpty() && !others.contains(featuredSpeaker)) {
                featuredSpeaker = java.util.Collections.min(others);
                if (viewMode == 1) rebuildGrid();
            }
            repaintSpeaking();
        });
    }

    @Override
    public void onModAction(byte action) {
        SwingUtilities.invokeLater(() -> {
            if (action == Room.ACT_MUTE) {
                if (audio.isMicOn()) {
                    audio.setMic(false, null);
                    micButton.setText("Mic off");
                    micButton.setBackground(DeskApp.INK_2);
                    client.sendState(share.isRunning(), false, false);
                }
                showToast(webinar() && !facade.iAmMod() ? "In this webinar only the speakers talk. Raise your hand to ask."
                        : "The host muted you. Click Mic to talk again.");
            } else if (action == Room.ACT_STOP_SHARE) {
                if (share.isRunning()) stopSharing();
                showToast("The host stopped your screen sharing.");
            }
        });
    }

    @Override
    public void onAttendees(int count) {
        attendeeCount = count;
        SwingUtilities.invokeLater(this::rebuildGrid);
    }

    @Override
    public void onWaiting() {
        SwingUtilities.invokeLater(() -> {
            countLabel.setText("Waiting for the host to let you in…");
            showToast("You are in the waiting room. The host will let you in soon.");
        });
    }

    private javax.swing.JDialog admitDialog;

    /** Host and co-hosts: a small window for each person asking to join, with Admit and Deny. */
    private void showAdmit(List<Room.Waiting> list, boolean newcomer) {
        if (admitDialog != null) {
            admitDialog.dispose();
            admitDialog = null;
        }
        if (list.isEmpty()) return;
        Room.Waiting w = list.get(list.size() - 1);
        javax.swing.JDialog d = new javax.swing.JDialog(this, "Someone wants to join", false);
        JPanel p = new JPanel();
        p.setBackground(Color.WHITE);
        p.setBorder(new javax.swing.border.EmptyBorder(18, 20, 16, 20));
        p.setLayout(new javax.swing.BoxLayout(p, javax.swing.BoxLayout.Y_AXIS));
        JLabel title = DeskApp.label(w.name + " wants to join", Font.BOLD, 17, DeskApp.INK);
        title.setAlignmentX(0f);
        p.add(title);
        JLabel sub = DeskApp.label(list.size() > 1 ? list.size() + " people are waiting" : "In the waiting room",
                Font.PLAIN, 13, DeskApp.MUTED);
        sub.setAlignmentX(0f);
        p.add(sub);
        p.add(javax.swing.Box.createVerticalStrut(14));
        JPanel row = new JPanel(new java.awt.GridLayout(1, list.size() > 1 ? 3 : 2, 8, 0));
        row.setOpaque(false);
        row.setAlignmentX(0f);
        JButton deny = DeskApp.button("Deny", DeskApp.SOFT, DeskApp.VIOLET);
        deny.addActionListener(e -> client.hostCommand(Room.HC_DENY, w.id, false));
        JButton admit = DeskApp.button("Admit", DeskApp.VIOLET, Color.WHITE);
        admit.addActionListener(e -> client.hostCommand(Room.HC_ADMIT, w.id, false));
        row.add(deny);
        row.add(admit);
        if (list.size() > 1) {
            JButton all = DeskApp.button("Admit all", DeskApp.VIOLET, Color.WHITE);
            all.addActionListener(e -> client.hostCommand(Room.HC_ADMIT_ALL, 0, false));
            row.add(all);
        }
        p.add(row);
        d.setContentPane(p);
        d.pack();
        d.setSize(Math.max(380, d.getWidth()), d.getHeight());
        d.setLocation(getX() + getWidth() - d.getWidth() - 24, getY() + 70);
        d.setAlwaysOnTop(true);
        d.setVisible(true);
        admitDialog = d;
        if (newcomer) java.awt.Toolkit.getDefaultToolkit().beep();
    }

    @Override
    public void onWaitList(List<Room.Waiting> list) {
        SwingUtilities.invokeLater(() -> {
            boolean more = list.size() > waitList.size();
            waitList = list;
            if (facade.iAmMod()) showAdmit(list, more);
            side.refresh();
            updateExtraButtons();
        });
    }

    @Override
    public void onPoll(Room.Poll p) {
        MeetingLog l = log;
        if (l != null) l.poll(p);
        SwingUtilities.invokeLater(() -> {
            poll = p;
            if (pollWindow == null) pollWindow = new DeskExtras.PollWindow(this, facade);
            boolean fresh = pollWindow.update(p);
            if (p != null && p.open && fresh) {
                pollWindow.setVisible(true);
                pollWindow.toFront();
            }
            updateExtraButtons();
        });
    }

    @Override
    public void onPointer(int fromId, int owner, byte kind, int color, short[] points) {
        tools.received(owner, kind, color, points);
        SwingUtilities.invokeLater(() -> {
            if (focusId == owner) focusTile.repaint();
            Tile t = tiles.get(owner);
            if (t != null) t.repaint();
        });
    }

    @Override
    public void onFile(int fromId, int target, byte kind, byte[] body, int offset) {
        tools.received(fromId, kind, body, offset);
    }

    @Override
    public void onQuiz(byte[] body) {
        tools.quizMessage(body);
    }

    @Override
    public void onWhiteboard(int fromId, byte op, Room.Stroke stroke) {
        SwingUtilities.invokeLater(() -> {
            if (board != null && board.isVisible()) {
                if (stroke != null) board.add(stroke);
                else board.clear();
            } else if (stroke != null && System.currentTimeMillis() - lastBoardToast > 15000) {
                lastBoardToast = System.currentTimeMillis();
                showToast("Someone is drawing on the whiteboard. Click Whiteboard to see it.");
            }
        });
    }

    // ------------------------------------------------------------------ one screen tile

    private final class Tile extends JComponent {
        int personId;
        final boolean big;
        private Rectangle imageRect;

        Tile(int personId, boolean big) {
            this.personId = personId;
            this.big = big;
            setPreferredSize(new Dimension(320, 200));
            if (!big) {
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        showFocus(Tile.this.personId);
                    }
                });
            }
        }

        /** Converts a point on this tile to 0..1 on the shared screen, or null if outside it. */
        float[] toScreen(int x, int y) {
            Rectangle r = imageRect;
            if (r == null || r.width <= 0 || r.height <= 0) return null;
            float nx = (x - r.x) / (float) r.width;
            float ny = (y - r.y) / (float) r.height;
            if (nx < 0 || nx > 1 || ny < 0 || ny > 1) return null;
            return new float[]{nx, ny};
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            int pad = big ? 12 : 0;
            int w = getWidth() - pad * 2;
            int h = getHeight() - (big ? 8 : 0);
            g.translate(pad, 0);
            RoundRectangle2D box = new RoundRectangle2D.Float(0, 0, w - 1, h - 1, 22, 22);
            g.setColor(DeskApp.INK_2);
            g.fill(box);

            Room.Person p = people.get(personId);
            BufferedImage img = screens.get(personId);
            BufferedImage cam = cameras.get(personId);
            boolean camOnly = img == null && cam != null;
            if (camOnly) img = cam;
            if (img != null) {
                double k = Math.min((w - 16) / (double) img.getWidth(), (h - 16) / (double) img.getHeight());
                int iw = (int) (img.getWidth() * k);
                int ih = (int) (img.getHeight() * k);
                int ix = (w - iw) / 2;
                int iy = (h - ih) / 2;
                g.drawImage(img, ix, iy, iw, ih, null);
                imageRect = camOnly ? null : new Rectangle(ix + pad, iy, iw, ih);
                if (!camOnly) tools.paint(g, personId, new Rectangle(ix, iy, iw, ih));
                if (!camOnly && cam != null) {
                    // Camera as a small picture in the corner of the shared screen.
                    int cw = Math.max(80, (int) (w * (big ? 0.22 : 0.3)));
                    int ch = (int) (cw * cam.getHeight() / (double) cam.getWidth());
                    int cx = w - cw - 12;
                    int cy = h - ch - 44;
                    g.drawImage(cam, cx, cy, cw, ch, null);
                    g.setColor(DeskApp.PAPER);
                    g.setStroke(new BasicStroke(2f));
                    g.drawRect(cx, cy, cw, ch);
                }
            } else {
                imageRect = null;
                String initials = initials(p != null ? p.name : "…");
                int d = Math.min(Math.min(w, h) / 3, 120);
                g.setColor(DeskApp.VIOLET);
                g.fillOval((w - d) / 2, (h - d) / 2 - 10, d, d);
                g.setColor(DeskApp.PAPER);
                g.setFont(DeskApp.font(Font.BOLD, Math.max(14, d / 3)));
                FontMetrics fm = g.getFontMetrics();
                g.drawString(initials, (w - fm.stringWidth(initials)) / 2,
                        (h - d) / 2 - 10 + (d + fm.getAscent() - fm.getDescent()) / 2);
                if (p != null) {
                    g.setFont(DeskApp.font(Font.PLAIN, 12));
                    g.setColor(new Color(0xC9C5E8));
                    String s = p.id == myId ? "Click Share screen to show your screen" : "Not sharing a screen";
                    fm = g.getFontMetrics();
                    g.drawString(s, (w - fm.stringWidth(s)) / 2, (h + d) / 2 + 14);
                }
            }

            if (p != null) {
                boolean talking = DeskMeeting.this.speaking.contains(p.id) || audio.mixer.isSpeaking(p.id)
                        || (p.id == myId && audio.micLevel() > 8);
                boolean iControl = controlling.contains(p.id);
                boolean controlsMe = control.controllerId() == p.id;
                Color ring = iControl ? DeskApp.VIOLET : controlsMe ? DeskApp.RED : talking ? DeskApp.TEAL : null;
                if (ring != null) {
                    g.setColor(ring);
                    g.setStroke(new BasicStroke(3.5f));
                    g.draw(new RoundRectangle2D.Float(1.5f, 1.5f, w - 4, h - 4, 22, 22));
                }
                String label = p.name + (p.id == myId ? " (you)" : "")
                        + (Room.KIND_WINDOWS.equals(p.kind) ? " · PC" : " · Phone")
                        + (p.role().isEmpty() ? "" : " · " + p.role());
                chip(g, label, 10, h - 34, new Color(20, 17, 46, 210), DeskApp.PAPER);
                int x = w - 10;
                if (p.sharing) x = chipRight(g, "LIVE", x, 10, DeskApp.TEAL, DeskApp.INK);
                if (p.cameraOn) x = chipRight(g, "Camera", x, 10, DeskApp.VIOLET, DeskApp.PAPER);
                if (p.hand) x = chipRight(g, "Hand raised", x, 10, DeskApp.TEAL, DeskApp.INK);
                x = chipRight(g, p.micOn ? "Mic on" : "Muted", x, 10,
                        p.micOn ? new Color(20, 17, 46, 210) : new Color(90, 30, 30, 210), DeskApp.PAPER);
                if (iControl) chipRight(g, "You control", x, 10, DeskApp.VIOLET, DeskApp.PAPER);
                if (controlsMe) chipRight(g, "Controls you", x, 10, DeskApp.RED, DeskApp.PAPER);
            }
            g.dispose();
        }

        private void chip(Graphics2D g, String s, int x, int y, Color bg, Color fg) {
            g.setFont(DeskApp.font(Font.BOLD, 12));
            FontMetrics fm = g.getFontMetrics();
            int w = fm.stringWidth(s) + 16;
            g.setColor(bg);
            g.fill(new RoundRectangle2D.Float(x, y, w, 24, 12, 12));
            g.setColor(fg);
            g.drawString(s, x + 8, y + 16);
        }

        private int chipRight(Graphics2D g, String s, int right, int y, Color bg, Color fg) {
            g.setFont(DeskApp.font(Font.BOLD, 12));
            int w = g.getFontMetrics().stringWidth(s) + 16;
            chip(g, s, right - w, y, bg, fg);
            return right - w - 6;
        }
    }

    private static String initials(String name) {
        String[] parts = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!part.isEmpty() && sb.length() < 2) sb.append(Character.toUpperCase(part.charAt(0)));
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }
}
