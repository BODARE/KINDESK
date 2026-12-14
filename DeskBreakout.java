package app.kindesk;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridLayout;
import java.util.Collection;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.border.EmptyBorder;

/**
 * Breakout rooms for the host and co-hosts: open rooms (everyone is split automatically),
 * move people, visit a room, send a message to every room, and close all rooms.
 */
final class DeskBreakout extends JDialog {

    interface Meeting {
        Collection<Room.Person> people();

        int myId();

        int roomCount();

        RoomClient client();
    }

    private static final Color PANEL = new Color(0x1D1942);
    private final Meeting m;
    private final JPanel body = new JPanel();

    DeskBreakout(Frame owner, Meeting m) {
        super(owner, "Breakout rooms", false);
        this.m = m;
        setSize(480, 560);
        setLocationRelativeTo(owner);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBackground(DeskApp.INK);
        body.setBorder(new EmptyBorder(16, 16, 16, 16));
        JScrollPane sp = new JScrollPane(body);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        setContentPane(sp);
        refresh();
    }

    /** Rebuilds the window from the latest meeting state. Call on the Swing thread. */
    void refresh() {
        body.removeAll();
        int count = m.roomCount();
        if (count == 0) {
            body.add(left(DeskApp.label("Split the meeting into smaller rooms", Font.BOLD, 16, DeskApp.PAPER)));
            body.add(left(DeskApp.label("<html>Everyone except hosts and co-hosts is spread evenly across the rooms. "
                    + "In a room, people only see, hear and chat with that room.</html>", Font.PLAIN, 13, new Color(0xC9C5E8))));
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 10));
            row.setOpaque(false);
            row.add(DeskApp.label("Number of rooms:", Font.PLAIN, 14, DeskApp.PAPER));
            JSpinner rooms = new JSpinner(new SpinnerNumberModel(2, 2, Room.MAX_BREAKOUT_ROOMS, 1));
            rooms.setPreferredSize(new Dimension(70, 32));
            row.add(rooms);
            body.add(row);
            JButton open = DeskApp.button("Open rooms", DeskApp.VIOLET, DeskApp.PAPER);
            open.addActionListener(e -> m.client().openBreakout((Integer) rooms.getValue(), true));
            body.add(left(open));
        } else {
            body.add(left(DeskApp.label(count + " breakout rooms are open", Font.BOLD, 16, DeskApp.PAPER)));
            body.add(left(DeskApp.label("Choose a room for anyone, including yourself (to visit).", Font.PLAIN, 13,
                    new Color(0xC9C5E8))));
            String[] names = new String[count + 1];
            names[0] = "Main room";
            for (int i = 1; i <= count; i++) names[i] = "Room " + i;
            JPanel list = new JPanel(new GridLayout(0, 1, 0, 6));
            list.setOpaque(false);
            for (Room.Person p : m.people()) {
                JPanel row = new JPanel(new BorderLayout(10, 0));
                row.setBackground(PANEL);
                row.setBorder(new EmptyBorder(6, 10, 6, 10));
                String label = p.name + (p.id == m.myId() ? " (you)" : "") + (p.role().isEmpty() ? "" : " · " + p.role());
                row.add(DeskApp.label(label, Font.PLAIN, 14, DeskApp.PAPER), BorderLayout.CENTER);
                JComboBox<String> room = new JComboBox<>(names);
                room.setSelectedIndex(Math.min(p.room, count));
                boolean canMove = !p.host || p.id == m.myId();
                room.setEnabled(canMove);
                room.addActionListener(e -> {
                    if (room.getSelectedIndex() != p.room) m.client().moveToRoom(p.id, room.getSelectedIndex());
                });
                row.add(room, BorderLayout.EAST);
                list.add(row);
            }
            body.add(list);
            body.add(left(DeskApp.label("Message to every room", Font.BOLD, 14, DeskApp.TEAL)));
            JPanel msgRow = new JPanel(new BorderLayout(8, 0));
            msgRow.setOpaque(false);
            JTextField msg = new JTextField();
            msg.setFont(DeskApp.font(Font.PLAIN, 14));
            msgRow.add(msg, BorderLayout.CENTER);
            JButton send = DeskApp.button("Send", DeskApp.VIOLET, DeskApp.PAPER);
            send.addActionListener(e -> {
                String t = msg.getText().trim();
                if (t.isEmpty()) return;
                m.client().broadcastToRooms(t);
                msg.setText("");
            });
            msgRow.add(send, BorderLayout.EAST);
            msgRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
            body.add(msgRow);
            JButton close = DeskApp.button("Close all rooms", DeskApp.RED, DeskApp.PAPER);
            close.addActionListener(e -> m.client().closeBreakout());
            body.add(left(close));
        }
        body.revalidate();
        body.repaint();
    }

    private static JPanel left(javax.swing.JComponent c) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 8));
        p.setOpaque(false);
        p.add(c);
        p.setBorder(BorderFactory.createEmptyBorder());
        return p;
    }
}
