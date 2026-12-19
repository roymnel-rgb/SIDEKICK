package app.sidekick.desktop;

import app.sidekick.core.*;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/** Simple window: type a reminder, see the list, mark things done. Alerts come from the background service. */
final class SidekickWindow {
    private final Path dir = Sidekick.syncDir();
    private final String device;
    private final ReminderStore store;
    private final ZoneId zone = ZoneId.systemDefault();
    private final DefaultListModel<Reminder> model = new DefaultListModel<>();
    private final JList<Reminder> list = new JList<>(model);
    private final JTextField input = new JTextField();
    private final JLabel status = new JLabel(" ");

    private SidekickWindow() throws Exception {
        device = Sidekick.deviceId();
        store = new ReminderStore(device);
    }

    static void launch() throws Exception {
        SidekickWindow w = new SidekickWindow();
        SwingUtilities.invokeLater(w::build);
    }

    private void build() {
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
        Font big = new Font(Font.SANS_SERIF, Font.PLAIN, 18);

        JFrame f = new JFrame("Sidekick");
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        f.setIconImage(icon());

        input.setFont(big);
        input.putClientProperty("JTextField.placeholderText", "What do you need to remember?");
        JButton add = new JButton("Add");
        add.setFont(big);
        JPanel top = new JPanel(new BorderLayout(8, 8));
        top.add(input, BorderLayout.CENTER);
        top.add(add, BorderLayout.EAST);
        top.setBorder(BorderFactory.createEmptyBorder(10, 10, 6, 10));

        list.setFont(big);
        list.setFixedCellHeight(34);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foc) {
                Reminder r = (Reminder) v;
                ZonedDateTime fire = r.fireAt();
                String when = fire == null ? "NEEDS A TIME" : Sidekick.FMT.format(fire);
                String extra = (r.recurrence.isRepeating() ? "  \u21bb" : "") + (r.timeAssumed ? "  (time assumed)" : "");
                JLabel c = (JLabel) super.getListCellRendererComponent(l, when + "    " + r.text + extra, i, sel, foc);
                boolean due = fire != null && !fire.isAfter(ZonedDateTime.now(zone));
                if (!sel && due) c.setForeground(new Color(0xB00020));
                if (!sel && fire == null) c.setForeground(new Color(0x8A5A00));
                c.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
                return c;
            }
        });

        JButton done = new JButton("Done");
        JButton snooze = new JButton("Snooze 10 min");
        JButton setTime = new JButton("Set time\u2026");
        JButton delete = new JButton("Delete");
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        for (JButton b : new JButton[]{done, snooze, setTime, delete}) { b.setFont(big); bottom.add(b); }
        status.setBorder(BorderFactory.createEmptyBorder(0, 14, 8, 10));
        JPanel south = new JPanel(new BorderLayout());
        south.add(bottom, BorderLayout.NORTH);
        south.add(status, BorderLayout.SOUTH);

        f.add(top, BorderLayout.NORTH);
        f.add(new JScrollPane(list), BorderLayout.CENTER);
        f.add(south, BorderLayout.SOUTH);
        f.setSize(720, 520);
        f.setLocationRelativeTo(null);

        Runnable doAdd = () -> {
            String phrase = input.getText().trim();
            if (phrase.isEmpty()) return;
            Reminder r = store.addFromPhrase(phrase, now());
            input.setText("");
            save();
            say(r.due == null ? "Saved to inbox. Pick it and press \u201cSet time\u2026\u201d."
                    : "Got it: " + Sidekick.FMT.format(r.due) + (r.timeAssumed ? " (time assumed)" : ""));
        };
        add.addActionListener(e -> doAdd.run());
        input.addActionListener(e -> doAdd.run());
        done.addActionListener(e -> act(r -> { Reminder x = store.complete(r.id, now()); say("Done."); }));
        snooze.addActionListener(e -> act(r -> { store.snooze(r.id, 10, now()); say("Snoozed 10 minutes."); }));
        delete.addActionListener(e -> act(r -> { store.delete(r.id, now()); say("Deleted."); }));
        setTime.addActionListener(e -> act(r -> {
            String s = JOptionPane.showInputDialog(f, "When? (e.g. tomorrow at 9, in 20 minutes, 5pm)", "Set time", JOptionPane.QUESTION_MESSAGE);
            if (s == null || s.isBlank()) return;
            PhraseParser.Result t = PhraseParser.parse("x " + s, now());
            if (t.due == null) { say("Couldn't find a time in that."); return; }
            store.setDue(r.id, t.due, now());
            say("Set: " + Sidekick.FMT.format(t.due));
        }));
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) { done.doClick(); }
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "del");
        list.getActionMap().put("del", new AbstractAction() { public void actionPerformed(java.awt.event.ActionEvent e) { delete.doClick(); } });

        new javax.swing.Timer(15_000, e -> refresh()).start();
        refresh();
        f.setVisible(true);
        input.requestFocusInWindow();
    }

    private ZonedDateTime now() { return ZonedDateTime.now(zone); }

    private void act(java.util.function.Consumer<Reminder> what) {
        Reminder r = list.getSelectedValue();
        if (r == null) { say("Pick a reminder first."); return; }
        what.accept(r);
        save();
    }

    private void save() {
        try { store.prune(now()); FolderSync.sync(dir, device, store); } catch (Exception e) { say("Sync problem: " + e.getMessage()); }
        reload();
    }

    private void refresh() {
        try { FolderSync.sync(dir, device, store); } catch (Exception e) { say("Sync problem: " + e.getMessage()); }
        reload();
    }

    private void reload() {
        Reminder sel = list.getSelectedValue();
        List<Reminder> items = store.active();
        model.clear();
        for (Reminder r : items) model.addElement(r);
        if (sel != null) for (int i = 0; i < model.size(); i++) if (model.get(i).id.equals(sel.id)) list.setSelectedIndex(i);
    }

    private void say(String s) { status.setText(s); }

    private static Image icon() {
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x1B1B1F)); g.fillRoundRect(2, 2, 60, 60, 16, 16);
        g.setColor(new Color(0xE53935)); g.fillOval(16, 26, 32, 12);
        g.setColor(new Color(0xFF8A80)); g.fillOval(26, 28, 12, 8);
        g.dispose();
        return im;
    }
}
