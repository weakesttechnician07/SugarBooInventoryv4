package com.mycompany.sugarbooinventoryv4;

import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Arrays;
import java.util.HashSet;
import javax.swing.*;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.text.JTextComponent;

/** Palette, fonts and the rounded custom-painted components used by every Inventory window. */
public final class Ui {

    private Ui() { }

    // ---- palette ----
    static final Color PINK = new Color(247, 48, 105);
    static final Color DARK_PINK = new Color(226, 25, 82);
    static final Color PALE_PINK = new Color(255, 241, 246);
    static final Color BORDER = new Color(255, 220, 231);
    static final Color BG = new Color(255, 247, 250);
    static final Color TEXT = new Color(34, 43, 62);
    static final Color MUTED = new Color(139, 157, 184);
    static final Color GREEN = new Color(0, 174, 125);
    static final Color GREEN_BG = new Color(235, 255, 247);
    static final Color GREEN_LINE = new Color(160, 245, 210);
    static final Color ORANGE = new Color(240, 150, 0);
    static final Color ORANGE_BG = new Color(255, 247, 228);
    static final Color RED = new Color(214, 40, 57);
    static final Color RED_BG = new Color(255, 236, 238);
    static final Color WHITE = Color.WHITE;

    // ---- fonts: the SAME two fonts as the POS ----
    // Bakerie Rough = titles (DISPLAY), Quicksand = everything else (BODY).
    // To try another font: put the file in src/main/resources/fonts, change its name below, then Clean and Build.
    // If a file is missing, the program still works (system font) and prints a "[fonts]" line in the Output window.

    /** false = use the body font for titles too (in case Bakerie Rough looks too rough somewhere). */
    static boolean USE_BAKERIE = true;
    private static final String DISPLAY_FILE = "/fonts/BakerieRough-Black.otf";
    private static final String BODY_REGULAR_FILE = "/fonts/Quicksand_Book.otf";
    private static final String BODY_BOLD_FILE = "/fonts/Quicksand_Bold.otf";

    private static Font displayBase, bodyRegular, bodyBold;
    private static String family, serifFamily;       // system fonts, used only when a file is missing
    private static boolean loaded;

    private static synchronized void load() {
        if (loaded) return;
        loaded = true;
        displayBase = read(DISPLAY_FILE, false);
        bodyRegular = read(BODY_REGULAR_FILE, true);
        bodyBold = read(BODY_BOLD_FILE, true);
        if (bodyRegular == null) bodyRegular = bodyBold;
        if (bodyBold == null) bodyBold = bodyRegular;
        pickFamilies();
    }

    /** needsPeso: the body font is used for prices, so it must be able to show the peso sign. */
    private static Font read(String path, boolean needsPeso) {
        try (java.io.InputStream in = Ui.class.getResourceAsStream(path)) {
            if (in == null) {
                System.err.println("[fonts] File not found: " + path + " (put it in src/main/resources/fonts, then Clean and Build)");
                return null;
            }
            Font f = Font.createFont(Font.TRUETYPE_FONT, in);          // also reads .otf
            if (needsPeso && !f.canDisplay('\u20B1')) {
                System.err.println("[fonts] " + path + " has no peso sign, so it is not used for body text.");
                return null;
            }
            GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(f);
            return f;
        } catch (Exception ex) {
            System.err.println("[fonts] Could not read " + path + ": " + ex);
            return null;
        }
    }

    private static synchronized void pickFamilies() {
        if (family != null) return;
        HashSet<String> all = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        family = Font.SANS_SERIF;
        for (String candidate : new String[]{"Segoe UI", "Inter"}) {       // first one that can show the peso sign
            if (all.contains(candidate) && new Font(candidate, Font.PLAIN, 12).canDisplay('\u20B1')) {
                family = candidate;
                break;
            }
        }
        serifFamily = all.contains("Georgia") ? "Georgia" : Font.SERIF;
    }

    /** Normal text. style = Font.PLAIN or Font.BOLD. */
    static Font font(int style, float size) {
        load();
        Font f = style == Font.BOLD ? bodyBold : bodyRegular;
        if (f != null) return f.deriveFont(Font.PLAIN, size);
        return new Font(family, style, 1).deriveFont(size);
    }

    /** Big text: titles and the logo letter (Bakerie Rough). */
    static Font display(float size) {
        load();
        if (USE_BAKERIE && displayBase != null) return displayBase.deriveFont(Font.PLAIN, size);
        if (bodyBold == null && displayBase == null) return new Font(serifFamily, Font.BOLD, 1).deriveFont(size);
        return font(Font.BOLD, size);
    }

    /** Old name of display(); the windows still call it. */
    static Font serif(float size) {
        return display(size);
    }

    static Font mono(float size) {
        return new Font(Font.MONOSPACED, Font.BOLD, 1).deriveFont(size);
    }

    // ---- helpers ----
    static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    static Color mix(Color a, Color b, float t) {
        return new Color(
                Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    static String peso(double v) {
        return String.format(java.util.Locale.US, "\u20B1%,.2f", v);
    }

    /** A rounded pill with optional dot and centered text. */
    static void pill(Graphics2D g, String text, Font f, Color fg, Color bg, Color line, boolean dot,
                     int cx, int cy, int minW) {
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        int tw = fm.stringWidth(text) + (dot ? 14 : 0);
        int w = Math.max(minW, tw + 22), h = fm.getHeight() + 8;
        int x = cx - w / 2, y = cy - h / 2;
        g.setColor(bg);
        g.fill(new RoundRectangle2D.Float(x, y, w, h, h, h));
        if (line != null) {
            g.setColor(line);
            g.setStroke(new BasicStroke(1f));
            g.draw(new RoundRectangle2D.Float(x + 0.5f, y + 0.5f, w - 1, h - 1, h, h));
        }
        int tx = cx - tw / 2;
        g.setColor(fg);
        if (dot) {
            g.fill(new Ellipse2D.Float(tx, cy - 3, 6, 6));
            tx += 14;
        }
        g.drawString(text, tx, cy - (fm.getHeight() / 2) + fm.getAscent());
    }

    // ---- glyphs (drawn, so no icon fonts or image files are needed) ----
    enum Glyph { NONE, PLUS, MINUS, EDIT, TRASH, HISTORY, SEARCH }

    static void drawGlyph(Graphics2D g, Glyph gl, float cx, float cy, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (gl) {
            case PLUS:
                g.draw(new java.awt.geom.Line2D.Float(cx - 5, cy, cx + 5, cy));
                g.draw(new java.awt.geom.Line2D.Float(cx, cy - 5, cx, cy + 5));
                break;
            case MINUS:
                g.draw(new java.awt.geom.Line2D.Float(cx - 5, cy, cx + 5, cy));
                break;
            case EDIT:
                g.draw(new java.awt.geom.Line2D.Float(cx - 4, cy + 3, cx + 4, cy - 5));
                g.draw(new java.awt.geom.Line2D.Float(cx - 6, cy + 6, cx - 1, cy + 6));
                break;
            case TRASH:
                g.draw(new java.awt.geom.Line2D.Float(cx - 6, cy - 3, cx + 6, cy - 3));
                g.draw(new java.awt.geom.Line2D.Float(cx - 2, cy - 6, cx + 2, cy - 6));
                Path2D body = new Path2D.Float();
                body.moveTo(cx - 4, cy - 1);
                body.lineTo(cx - 3.5f, cy + 6);
                body.lineTo(cx + 3.5f, cy + 6);
                body.lineTo(cx + 4, cy - 1);
                g.draw(body);
                break;
            case HISTORY:
                g.draw(new Arc2D.Float(cx - 6, cy - 6, 12, 12, 30, 300, Arc2D.OPEN));
                g.draw(new java.awt.geom.Line2D.Float(cx, cy, cx, cy - 3));
                g.draw(new java.awt.geom.Line2D.Float(cx, cy, cx + 3, cy + 1));
                break;
            case SEARCH:
                g.draw(new Ellipse2D.Float(cx - 6, cy - 6, 10, 10));
                g.draw(new java.awt.geom.Line2D.Float(cx + 2, cy + 2, cx + 6, cy + 6));
                break;
            default:
                break;
        }
    }

    // ---- components ----

    /** A panel with a rounded fill and border. Children are clipped to the rounded shape. */
    static class RoundPanel extends JPanel {
        private Color fill, line;
        private final int arc;

        RoundPanel(Color fill, Color line, int arc) {
            this.fill = fill;
            this.line = line;
            this.arc = arc;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setColor(fill);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), arc, arc));
            g2.dispose();
        }

        @Override
        protected void paintChildren(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.clip(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), arc, arc));
            super.paintChildren(g2);
            g2.dispose();
            if (line != null) {
                Graphics2D b = smooth(g);
                b.setColor(line);
                b.setStroke(new BasicStroke(1.2f));
                b.draw(new RoundRectangle2D.Float(0.6f, 0.6f, getWidth() - 1.2f, getHeight() - 1.2f, arc, arc));
                b.dispose();
            }
        }
    }

    /** Pill-shaped button (or a small rounded square with a drawn icon). */
    static class Btn extends JButton {
        private final Color fg, bg, line;
        private final Glyph glyph;
        private final int arc;
        private boolean on;
        private Color onColor;

        Btn(String text, Color fg, Color bg, Color line) {
            this(text, fg, bg, line, Glyph.NONE, -1);
        }

        private Btn(String text, Color fg, Color bg, Color line, Glyph glyph, int arc) {
            super(text);
            this.fg = fg;
            this.bg = bg;
            this.line = line;
            this.glyph = glyph;
            this.arc = arc;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setMargin(new Insets(0, 0, 0, 0));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(font(Font.BOLD, 12f));
        }

        static Btn primary(String t) { return new Btn(t, WHITE, PINK, PINK); }
        static Btn outline(String t, Color fg) { return new Btn(t, fg, WHITE, BORDER); }
        static Btn tint(String t, Color fg, Color bg, Color line) { return new Btn(t, fg, bg, line); }

        static Btn icon(Glyph g, Color fg, Color bg, Color line, String tip) {
            Btn b = new Btn("", fg, bg, line, g, 11);
            b.setToolTipText(tip);
            b.setPreferredSize(new Dimension(34, 34));
            return b;
        }

        /** Fill color used when the button is switched on (selected filter). */
        Btn onColor(Color c) {
            onColor = c;
            return this;
        }

        void setOn(boolean v) {
            on = v;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            int w = getWidth(), h = getHeight();
            boolean hover = isEnabled() && getModel().isRollover();
            boolean pressed = isEnabled() && getModel().isPressed();
            Color f = fg, b = bg, l = line;
            if (on) {
                b = onColor != null ? onColor : f;
                l = b;
                f = WHITE;
            } else if (bg == PINK) {
                if (hover) b = DARK_PINK;
            } else if (hover) {
                b = mix(bg, fg, 0.10f);
            }
            if (pressed) b = mix(b, Color.BLACK, 0.10f);
            if (!isEnabled()) {
                f = mix(f, WHITE, 0.6f);
                b = mix(b, WHITE, 0.5f);
                l = mix(l, WHITE, 0.5f);
            }
            int a = arc < 0 ? h : arc;
            g2.setColor(b);
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, a, a));
            g2.setColor(l);
            g2.setStroke(new BasicStroke(1.2f));
            g2.draw(new RoundRectangle2D.Float(0.6f, 0.6f, w - 1.2f, h - 1.2f, a, a));
            if (glyph != Glyph.NONE) {
                drawGlyph(g2, glyph, w / 2f, h / 2f, f);
            } else {
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                g2.setColor(f);
                g2.drawString(getText(), (w - fm.stringWidth(getText())) / 2,
                        (h - fm.getHeight()) / 2 + fm.getAscent());
            }
            g2.dispose();
        }

        @Override
        public Dimension getPreferredSize() {
            if (glyph != Glyph.NONE) return super.getPreferredSize();
            return new Dimension(getFontMetrics(getFont()).stringWidth(getText()) + 32, 38);
        }
    }

    private static void paintField(Graphics g, JTextComponent c, boolean search) {
        Graphics2D g2 = smooth(g);
        boolean focused = c.isFocusOwner();
        g2.setColor(c.isEditable() ? WHITE : PALE_PINK);
        g2.fill(new RoundRectangle2D.Float(0, 0, c.getWidth(), c.getHeight(), 14, 14));
        g2.setColor(focused ? PINK : BORDER);
        g2.setStroke(new BasicStroke(focused ? 1.6f : 1.2f));
        g2.draw(new RoundRectangle2D.Float(0.8f, 0.8f, c.getWidth() - 1.6f, c.getHeight() - 1.6f, 14, 14));
        if (search) drawGlyph(g2, Glyph.SEARCH, 20, c.getHeight() / 2f, PINK);
        g2.dispose();
    }

    private static void paintPlaceholder(Graphics g, JTextComponent c, String placeholder) {
        if (placeholder.isEmpty() || !c.getText().isEmpty()) return;
        Graphics2D p = smooth(g);
        p.setFont(c.getFont());
        p.setColor(MUTED);
        FontMetrics fm = p.getFontMetrics();
        p.drawString(placeholder, c.getInsets().left, (c.getHeight() - fm.getHeight()) / 2 + fm.getAscent());
        p.dispose();
    }

    /** Rounded text box. withSearchIcon puts a magnifier on the left. */
    static class RoundField extends JTextField {
        private String placeholder = "";
        private final boolean search;

        RoundField(int columns, boolean withSearchIcon) {
            super(columns);
            this.search = withSearchIcon;
            setOpaque(false);
            setFont(font(Font.PLAIN, 13f));
            setForeground(TEXT);
            setCaretColor(PINK);
            setSelectionColor(BORDER);
            setBorder(BorderFactory.createEmptyBorder(6, withSearchIcon ? 38 : 14, 6, 14));
            setPreferredSize(new Dimension(Math.max(120, columns * 9), 38));
        }

        RoundField(String text) {
            this(14, false);
            setText(text);
        }


        private Dimension fixed;
        @Override public void setPreferredSize(Dimension d) { fixed = d; super.setPreferredSize(d); }
        @Override public Dimension getPreferredSize() { return fixed != null ? new Dimension(fixed) : super.getPreferredSize(); }

        void setPlaceholder(String p) { placeholder = p; }

        @Override
        protected void paintComponent(Graphics g) {
            paintField(g, this, search);
            super.paintComponent(g);
            paintPlaceholder(g, this, placeholder);
        }
    }

    /** Rounded password box. */
    static class RoundPassword extends JPasswordField {
        private String placeholder = "";

        RoundPassword() {
            super(14);
            setOpaque(false);
            setFont(font(Font.PLAIN, 13f));
            setForeground(TEXT);
            setCaretColor(PINK);
            setSelectionColor(BORDER);
            setBorder(BorderFactory.createEmptyBorder(6, 14, 6, 14));
            setPreferredSize(new Dimension(160, 38));
        }


        private Dimension fixed;
        @Override public void setPreferredSize(Dimension d) { fixed = d; super.setPreferredSize(d); }
        @Override public Dimension getPreferredSize() { return fixed != null ? new Dimension(fixed) : super.getPreferredSize(); }

        void setPlaceholder(String p) { placeholder = p; }

        @Override
        protected void paintComponent(Graphics g) {
            paintField(g, this, false);
            super.paintComponent(g);
            paintPlaceholder(g, this, placeholder);
        }
    }

    /** Small status pill with an optional dot (Live Sync...). */
    static class Tag extends JComponent {
        private String text = "";
        private Color fg = MUTED, bg = PALE_PINK, line = BORDER;
        private boolean dot = true;

        void set(String text, Color fg, Color bg, Color line, boolean dot) {
            this.text = text;
            this.fg = fg;
            this.bg = bg;
            this.line = line;
            this.dot = dot;
            revalidate();
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(font(Font.BOLD, 11f));
            return new Dimension(fm.stringWidth(text) + (dot ? 14 : 0) + 24, 30);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            pill(g2, text, font(Font.BOLD, 11f), fg, bg, line, dot, getWidth() / 2, getHeight() / 2, getWidth() - 2);
            g2.dispose();
        }
    }

    /** Round avatar with an initial. */
    static class Avatar extends JComponent {
        private final String letter;
        private final int size;

        Avatar(String name, int size) {
            this.letter = name == null || name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase();
            this.size = size;
            setPreferredSize(new Dimension(size, size));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setColor(PINK);
            g2.fill(new Ellipse2D.Float(0, 0, size - 1, size - 1));
            g2.setColor(WHITE);
            g2.setFont(serif(size * 0.5f));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(letter, (size - fm.stringWidth(letter)) / 2f, (size - fm.getHeight()) / 2f + fm.getAscent());
            g2.dispose();
        }
    }

    /** Thin pink scroll bar without arrow buttons. */
    static class SlimScrollBarUI extends BasicScrollBarUI {
        private static JButton nothing() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension(0, 0));
            b.setMinimumSize(new Dimension(0, 0));
            b.setMaximumSize(new Dimension(0, 0));
            return b;
        }

        @Override protected JButton createDecreaseButton(int o) { return nothing(); }
        @Override protected JButton createIncreaseButton(int o) { return nothing(); }
        @Override protected void configureScrollBarColors() { }
        @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) { }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
            if (r.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g2 = smooth(g);
            g2.setColor(BORDER);
            g2.fill(new RoundRectangle2D.Float(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 6, 6));
            g2.dispose();
        }
    }

    static void slim(JScrollPane sp) {
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setViewportBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(WHITE);
        sp.getVerticalScrollBar().setUI(new SlimScrollBarUI());
        sp.getVerticalScrollBar().setPreferredSize(new Dimension(10, 0));
        sp.getVerticalScrollBar().setUnitIncrement(18);
    }

    /** Message boxes use the same font and a white background. Call once, before windows are made. */
    static void applyDialogDefaults() {
        UIManager.put("OptionPane.messageFont", font(Font.PLAIN, 13f));
        UIManager.put("OptionPane.buttonFont", font(Font.BOLD, 12f));
        UIManager.put("OptionPane.messageForeground", TEXT);
        UIManager.put("OptionPane.background", WHITE);
        UIManager.put("Panel.background", WHITE);
        UIManager.put("Label.font", font(Font.PLAIN, 13f));
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("Button.font", font(Font.BOLD, 12f));
        UIManager.put("Table.font", font(Font.PLAIN, 12f));
        UIManager.put("TableHeader.font", font(Font.BOLD, 11f));
    }
}
