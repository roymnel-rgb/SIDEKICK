package app.sidekick.desktop;

import app.sidekick.core.*;

import javax.swing.*;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.*;
import java.awt.event.*;
import java.awt.font.TextAttribute;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/** Sidekick window: dark K.I.T.T.-style look, type a reminder, see the list, act on it. Alerts come from the background service. */
final class SidekickWindow {
    // ---- palette ----
    static final Color BG = new Color(0x0B0B0E);
    static final Color CARD = new Color(0x15151B);
    static final Color CARD_SEL = new Color(0x241017);
    static final Color RED = new Color(0xFF2A2A);
    static final Color RED_DIM = new Color(0x6E1414);
    static final Color RED_DARK = new Color(0x2A0D0D);
    static final Color AMBER = new Color(0xFFB020);
    static final Color TEXT = new Color(0xF1F1F4);
    static final Color DIM = new Color(0x8C8C96);

    private final Path dir = Sidekick.syncDir();
    private final String device;
    private final ReminderStore store;
    private final ZoneId zone = ZoneId.systemDefault();
    private final DefaultListModel<Reminder> model = new DefaultListModel<>();
    private final JList<Reminder> list = new JList<>(model) {
        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            if (getModel().getSize() > 0) return;
            Graphics2D g = (Graphics2D) g0.create();
            quality(g);
            g.setFont(font(Font.BOLD, 26f, 0.25f));
            FontMetrics fm = g.getFontMetrics();
            String a = "ALL CLEAR";
            g.setColor(RED_DIM);
            g.drawString(a, (getWidth() - fm.stringWidth(a)) / 2, getHeight() / 3);
            g.setFont(font(Font.PLAIN, 14f, 0.04f));
            fm = g.getFontMetrics();
            String b = "Nothing to remember. Type something above.";
            g.setColor(DIM);
            g.drawString(b, (getWidth() - fm.stringWidth(b)) / 2, getHeight() / 3 + 30);
            g.dispose();
        }
    };
    private final Field input = new Field();
    private final JLabel status = new JLabel(" ");

    private SidekickWindow() throws Exception {
        device = Sidekick.deviceId();
        store = new ReminderStore(device);
    }

    static void launch() throws Exception {
        SidekickWindow w = new SidekickWindow();
        SwingUtilities.invokeLater(w::build);
    }

    // ---------------------------------------------------------------- window

    private void build() {
        darkDefaults();
        JFrame f = new JFrame("Sidekick");
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        f.setIconImage(icon());
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BG);
        f.setContentPane(root);

        // header: title + refresh, then the scanner bar
        JLabel title = new JLabel("SIDEKICK");
        title.setFont(font(Font.BOLD, 28f, 0.22f));
        title.setForeground(RED);
        JLabel sub = new JLabel("YOUR DAILY ASSISTANT");
        sub.setFont(font(Font.PLAIN, 11f, 0.30f));
        sub.setForeground(DIM);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(title);
        titles.add(sub);
        Btn refresh = new Btn("\u21BB  REFRESH", false);
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.setBorder(BorderFactory.createEmptyBorder(16, 20, 10, 20));
        head.add(titles, BorderLayout.WEST);
        JPanel rb = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 6));
        rb.setOpaque(false);
        rb.add(refresh);
        head.add(rb, BorderLayout.EAST);

        JPanel scannerWrap = new JPanel(new BorderLayout());
        scannerWrap.setOpaque(false);
        scannerWrap.setBorder(BorderFactory.createEmptyBorder(0, 20, 12, 20));
        scannerWrap.add(new Scanner());

        // input row
        Btn add = new Btn("ADD", true);
        JPanel inputRow = new JPanel(new BorderLayout(10, 0));
        inputRow.setOpaque(false);
        inputRow.setBorder(BorderFactory.createEmptyBorder(0, 20, 12, 20));
        inputRow.add(input, BorderLayout.CENTER);
        inputRow.add(add, BorderLayout.EAST);

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(head);
        top.add(scannerWrap);
        top.add(inputRow);
        root.add(top, BorderLayout.NORTH);

        // list of cards
        list.setBackground(BG);
        list.setOpaque(true);
        list.setFixedCellHeight(74);
        list.setCellRenderer(new Card());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane sp = new JScrollPane(list) {
            @Override public void paint(Graphics g) { super.paint(g); }
        };
        sp.setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 14));
        sp.getViewport().setBackground(BG);
        sp.setBackground(BG);
        sp.getVerticalScrollBar().setUI(new SlimBar());
        sp.getVerticalScrollBar().setPreferredSize(new Dimension(10, 10));
        sp.getVerticalScrollBar().setBackground(BG);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        root.add(sp, BorderLayout.CENTER);

        // bottom: actions + status
        Btn done = new Btn("\u2713  DONE", true);
        Btn snooze = new Btn("SNOOZE 10 MIN", false);
        Btn setTime = new Btn("SET TIME\u2026", false);
        Btn delete = new Btn("DELETE", false);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        for (Btn b : new Btn[]{done, snooze, setTime, delete}) actions.add(b);
        status.setFont(font(Font.PLAIN, 12f, 0.05f));
        status.setForeground(DIM);
        JPanel bottom = new JPanel(new BorderLayout(0, 8));
        bottom.setOpaque(false);
        bottom.setBorder(BorderFactory.createEmptyBorder(12, 20, 12, 20));
        bottom.add(actions, BorderLayout.NORTH);
        bottom.add(status, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);

        // behaviour
        Runnable doAdd = () -> {
            String phrase = input.getText().trim();
            if (phrase.isEmpty()) return;
            Reminder r = store.addFromPhrase(phrase, now());
            input.setText("");
            save();
            say(r.due == null ? "Saved to the inbox \u2014 select it and press SET TIME."
                    : "Got it: " + Sidekick.FMT.format(r.due) + (r.timeAssumed ? "  (time assumed)" : ""));
        };
        add.addActionListener(e -> doAdd.run());
        input.addActionListener(e -> doAdd.run());
        refresh.addActionListener(e -> { refresh(); say("Refreshed " + DateTimeFormatter.ofPattern("HH:mm:ss").format(now()) + "  \u00B7  " + model.size() + " reminders"); });
        done.addActionListener(e -> act(r -> { store.complete(r.id, now()); say("Done."); }));
        snooze.addActionListener(e -> act(r -> { store.snooze(r.id, 10, now()); say("Snoozed 10 minutes."); }));
        delete.addActionListener(e -> act(r -> { store.delete(r.id, now()); say("Deleted."); }));
        setTime.addActionListener(e -> act(r -> {
            String s = JOptionPane.showInputDialog(f, "When?  e.g.  tomorrow at 9,  in 20 minutes,  5pm,  next week",
                    "Set time", JOptionPane.PLAIN_MESSAGE);
            if (s == null || s.isBlank()) return;
            PhraseParser.Result t = PhraseParser.parse("x " + s, now());
            if (t.due == null) { say("Couldn't find a time in that."); return; }
            store.setDue(r.id, t.due, now());
            say("Set: " + Sidekick.FMT.format(t.due));
        }));
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) done.doClick(); }
        });
        bind(list, "DELETE", delete);
        bind(root, "F5", refresh);
        bind(root, "control R", refresh);

        new javax.swing.Timer(15_000, e -> refresh()).start();
        refresh();
        f.setSize(760, 700);
        f.setMinimumSize(new Dimension(560, 460));
        f.setLocationRelativeTo(null);
        f.setVisible(true);
        input.requestFocusInWindow();
    }

    private static void bind(JComponent c, String key, AbstractButton b) {
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), key);
        c.getActionMap().put(key, new AbstractAction() { public void actionPerformed(ActionEvent e) { b.doClick(); } });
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
        list.repaint();
    }

    private void say(String s) { status.setText(s); }

    // ---------------------------------------------------------------- look

    private static Font font(int style, float size, float tracking) {
        Font f = new Font("SansSerif", style, 12).deriveFont(size);
        return f.deriveFont(Map.of(TextAttribute.TRACKING, tracking));
    }

    private static void darkDefaults() {
        try { UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName()); } catch (Exception ignored) { }
        for (String k : new String[]{"Panel.background", "OptionPane.background", "OptionPane.messageForeground"})
            UIManager.put(k, k.endsWith("Foreground") ? TEXT : BG);
        UIManager.put("OptionPane.messageFont", font(Font.PLAIN, 14f, 0.02f));
        UIManager.put("OptionPane.buttonFont", font(Font.BOLD, 12f, 0.08f));
        UIManager.put("Button.background", CARD);
        UIManager.put("Button.foreground", TEXT);
        UIManager.put("Button.select", RED_DARK);
        UIManager.put("Button.focus", RED);
        UIManager.put("TextField.background", CARD);
        UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.caretForeground", RED);
        UIManager.put("TextField.selectionBackground", RED_DIM);
        UIManager.put("TextField.selectionForeground", TEXT);
        UIManager.put("TextField.border", BorderFactory.createLineBorder(RED_DIM));
    }

    static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    static Color mix(Color a, Color b, double t) {
        t = Math.max(0, Math.min(1, t));
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    private static Image icon() {
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        quality(g);
        g.setColor(new Color(0x1B1B1F)); g.fillRoundRect(2, 2, 60, 60, 16, 16);
        g.setColor(RED); g.fillOval(16, 26, 32, 12);
        g.setColor(new Color(0xFF8A80)); g.fillOval(26, 28, 12, 8);
        g.dispose();
        return im;
    }

    /** The red sweeping light from Knight Rider. */
    private static final class Scanner extends JComponent {
        private double pos = 0;
        private int dir = 1;

        Scanner() {
            setPreferredSize(new Dimension(100, 14));
            new javax.swing.Timer(30, e -> {
                pos += dir * 0.016;
                if (pos >= 1) { pos = 1; dir = -1; }
                if (pos <= 0) { pos = 0; dir = 1; }
                repaint();
            }).start();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            quality(g);
            int n = 32, gap = 4;
            double w = (getWidth() - gap * (n - 1)) / (double) n;
            int h = getHeight() - 4;
            for (int i = 0; i < n; i++) {
                double c = (i + 0.5) / n;
                double d = c - pos;
                boolean behind = d * dir < 0;
                double a = Math.max(0, 1 - Math.abs(d) * (behind ? 5.0 : 11.0));
                Color col = mix(RED_DARK, RED, a);
                double x = i * (w + gap);
                if (a > 0.45) {
                    g.setColor(new Color(RED.getRed(), RED.getGreen(), RED.getBlue(), (int) (60 * a)));
                    g.fillRoundRect((int) (x - 3), 0, (int) w + 6, getHeight(), 8, 8);
                }
                g.setColor(col);
                g.fillRoundRect((int) x, 2, (int) Math.ceil(w), h, 4, 4);
            }
            g.dispose();
        }
    }

    /** One reminder drawn as a card. */
    private final class Card extends JComponent implements ListCellRenderer<Reminder> {
        private Reminder r;
        private boolean sel;

        @Override public Component getListCellRendererComponent(JList<? extends Reminder> l, Reminder v, int i, boolean s, boolean f) {
            r = v; sel = s; return this;
        }

        @Override public Dimension getPreferredSize() { return new Dimension(100, 74); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            quality(g);
            int w = getWidth(), h = getHeight();
            g.setColor(BG); g.fillRect(0, 0, w, h);
            ZonedDateTime fire = r.fireAt();
            boolean inbox = fire == null;
            boolean overdue = !inbox && !fire.isAfter(ZonedDateTime.now(zone));
            Color accent = inbox ? AMBER : overdue ? RED : RED_DIM;

            RoundRectangle2DHelper.card(g, 6, 5, w - 12, h - 10, sel ? CARD_SEL : CARD, sel ? RED : mix(CARD, accent, 0.35));
            g.setColor(accent);
            g.fillRoundRect(6, 5, 6, h - 10, 6, 6);                 // left stripe
            g.fillRect(9, 5, 3, h - 10);

            g.setColor(TEXT);
            g.setFont(font(Font.BOLD, 17f, 0.01f));
            String text = r.text;
            FontMetrics fm = g.getFontMetrics();
            int maxW = w - 60;
            if (fm.stringWidth(text) > maxW) {
                while (text.length() > 1 && fm.stringWidth(text + "\u2026") > maxW) text = text.substring(0, text.length() - 1);
                text += "\u2026";
            }
            g.drawString(text, 28, 33);

            String when = inbox ? "NEEDS A TIME" : (overdue ? "OVERDUE  \u00B7  " : "") + Sidekick.FMT.format(fire).toUpperCase();
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 13));
            g.setColor(inbox ? AMBER : overdue ? RED : DIM);
            g.drawString(when, 28, 55);

            int x = 28 + g.getFontMetrics().stringWidth(when) + 16;
            g.setFont(font(Font.BOLD, 10f, 0.12f));
            if (r.recurrence.isRepeating()) x = chip(g, "\u21BB REPEATS", x, 44);
            if (r.timeAssumed) chip(g, "TIME ASSUMED", x, 44);
            g.dispose();
        }

        private int chip(Graphics2D g, String s, int x, int y) {
            FontMetrics fm = g.getFontMetrics();
            int w = fm.stringWidth(s) + 14;
            g.setColor(new Color(255, 255, 255, 18));
            g.fillRoundRect(x, y, w, 18, 10, 10);
            g.setColor(DIM);
            g.drawString(s, x + 7, y + 13);
            return x + w + 8;
        }
    }

    /** Empty-state note drawn through a helper so the list can stay a plain JList. */
    private static final class RoundRectangle2DHelper {
        static void card(Graphics2D g, int x, int y, int w, int h, Color fill, Color border) {
            g.setColor(fill);
            g.fillRoundRect(x, y, w, h, 14, 14);
            g.setColor(border);
            g.setStroke(new BasicStroke(1.2f));
            g.drawRoundRect(x, y, w - 1, h - 1, 14, 14);
        }
    }

    /** Rounded dark text box with a placeholder. */
    private static final class Field extends JTextField {
        Field() {
            setOpaque(false);
            setForeground(TEXT);
            setCaretColor(RED);
            setFont(font(Font.PLAIN, 17f, 0.01f));
            setBorder(BorderFactory.createEmptyBorder(11, 16, 11, 16));
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            quality(g);
            g.setColor(CARD);
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
            g.setColor(isFocusOwner() ? RED : RED_DIM);
            g.setStroke(new BasicStroke(isFocusOwner() ? 1.8f : 1.2f));
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
            g.dispose();
            super.paintComponent(g0);
            if (getText().isEmpty()) {
                Graphics2D p = (Graphics2D) g0.create();
                quality(p);
                p.setColor(DIM);
                p.setFont(getFont());
                p.drawString("What do you need to remember?", getInsets().left, (getHeight() + p.getFontMetrics().getAscent() - p.getFontMetrics().getDescent()) / 2);
                p.dispose();
            }
        }
    }

    /** Flat rounded button: filled red when primary, outlined otherwise. */
    private static final class Btn extends JButton {
        private final boolean primary;

        Btn(String text, boolean primary) {
            super(text);
            this.primary = primary;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(font(Font.BOLD, 12.5f, 0.10f));
            setForeground(TEXT);
            setBorder(BorderFactory.createEmptyBorder(11, 20, 11, 20));
        }

        @Override public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(d.width + 8, 40);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            quality(g);
            boolean hot = getModel().isRollover(), down = getModel().isPressed();
            int w = getWidth() - 1, h = getHeight() - 1;
            if (primary) {
                g.setPaint(new GradientPaint(0, 0, down ? RED_DIM : (hot ? new Color(0xFF4A4A) : RED), 0, h, down ? RED_DARK : new Color(0xC41818)));
                g.fillRoundRect(0, 0, w, h, 14, 14);
            } else {
                g.setColor(down ? RED_DARK : CARD);
                g.fillRoundRect(0, 0, w, h, 14, 14);
                g.setColor(hot ? RED : RED_DIM);
                g.setStroke(new BasicStroke(1.3f));
                g.drawRoundRect(0, 0, w, h, 14, 14);
            }
            g.setFont(getFont());
            FontMetrics fm = g.getFontMetrics();
            g.setColor(TEXT);
            g.drawString(getText(), (getWidth() - fm.stringWidth(getText())) / 2, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            g.dispose();
        }
    }

    /** Thin dark scroll bar. */
    private static final class SlimBar extends BasicScrollBarUI {
        @Override protected void configureScrollBarColors() { thumbColor = RED_DIM; trackColor = BG; }
        @Override protected JButton createDecreaseButton(int o) { return none(); }
        @Override protected JButton createIncreaseButton(int o) { return none(); }
        private static JButton none() { JButton b = new JButton(); b.setPreferredSize(new Dimension(0, 0)); return b; }
        @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) { g.setColor(BG); g.fillRect(r.x, r.y, r.width, r.height); }
        @Override protected void paintThumb(Graphics g0, JComponent c, Rectangle r) {
            Graphics2D g = (Graphics2D) g0.create();
            quality(g);
            g.setColor(isThumbRollover() ? RED : RED_DIM);
            g.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 8, 8);
            g.dispose();
        }
    }
}
