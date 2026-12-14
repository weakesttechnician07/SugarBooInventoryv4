package com.mycompany.sugarbooinventoryv4;

import com.mycompany.sugarbooinventoryv4.Auth.User;
import com.mycompany.sugarbooinventoryv4.Ui.Btn;
import com.mycompany.sugarbooinventoryv4.Ui.Glyph;
import com.mycompany.sugarbooinventoryv4.Ui.RoundField;
import com.mycompany.sugarbooinventoryv4.Ui.RoundPanel;
import org.bson.Document;
import org.bson.types.Binary;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Sugar Boo inventory window (rounded design, role-based). Every change is written to MongoDB Atlas
 * straight away (shared with the POS), and the list refreshes itself every 10 seconds.
 */
public class InventoryPanel extends JPanel {

    static final int REFRESH_MS = 10000;
    static final int MAX_PHOTO_SIDE = 400;           // stored photos are shrunk to fit 400 x 400
    private static final String[] CATEGORIES = {"Pastry", "Drink", "Dessert"};

    // ---------------------------------------------------------------- data

    /** One size of a drink (for example Small, 120.00). */
    static final class SizeOpt {
        final String label;
        final double price;

        SizeOpt(String label, double price) {
            this.label = label;
            this.price = price;
        }
    }

    /** One product as stored in the shared "products" collection. */
    static class Product {
        String sku, name, description, category;
        double price;
        int quantity, reorder;
        int photoHash;
        BufferedImage thumb;                          // null = no photo
        final List<SizeOpt> sizes = new ArrayList<>();  // empty = one plain price

        boolean outOfStock() { return quantity <= 0; }
        boolean lowStock() { return quantity <= reorder; }
        double value() { return price * quantity; }
        String sizeText() {
            StringBuilder sb = new StringBuilder();
            for (SizeOpt o : sizes) sb.append(o.label).append('=').append(o.price).append(',');
            return sb.toString();
        }

        String status() { return outOfStock() ? "OUT" : (lowStock() ? "LOW" : "OK"); }

        String signature() {
            return sku + '|' + name + '|' + description + '|' + category + '|' + price + '|'
                    + quantity + '|' + reorder + '|' + photoHash + '|' + sizeText() + ';';
        }
    }

    private final Map<String, BufferedImage> thumbCache = new ConcurrentHashMap<>();

    private static String text(Document d, String key) {
        Object v = d.get(key);
        return v == null ? "" : v.toString();
    }

    private static int whole(Document d, String key) {
        Number n = d.get(key, Number.class);          // may be Int32, Int64 or Double in the database
        return n == null ? 0 : n.intValue();
    }

    private Product toProduct(Document d) {
        Product p = new Product();
        p.sku = text(d, "sku");
        p.name = text(d, "name");
        p.description = text(d, "description");
        p.category = text(d, "category");
        Number price = d.get("price", Number.class);
        p.price = price == null ? 0 : price.doubleValue();
        p.quantity = whole(d, "quantity");
        p.reorder = whole(d, "reorderLevel");
        Object sz = d.get("sizes");
        if (sz instanceof List) {
            for (Object o : (List<?>) sz) {
                if (!(o instanceof Map)) continue;
                Object label = ((Map<?, ?>) o).get("label"), sp = ((Map<?, ?>) o).get("price");
                if (label != null && sp instanceof Number) p.sizes.add(new SizeOpt(label.toString(), ((Number) sp).doubleValue()));
            }
        }
        byte[] bytes = null;
        Object photo = d.get("photo");
        if (photo instanceof Binary) bytes = ((Binary) photo).getData();
        p.photoHash = Arrays.hashCode(bytes);
        p.thumb = thumbFor(p.sku, bytes, p.photoHash);
        return p;
    }

    private BufferedImage thumbFor(String sku, byte[] bytes, int hash) {
        if (bytes == null || bytes.length == 0) return null;
        String key = sku + '|' + hash;
        BufferedImage cached = thumbCache.get(key);
        if (cached != null) return cached;
        BufferedImage img = decode(bytes);
        if (img == null) return null;
        if (img.getWidth() == 131 && img.getHeight() == 150) {        // old ready-made card art: keep only the photo
            img = img.getSubimage(24, 35, 83, 80);
        }
        BufferedImage t = cover(img, 40, 40, 12);
        thumbCache.put(key, t);
        return t;
    }

    // ---------------------------------------------------------------- images

    static BufferedImage decode(byte[] bytes) {
        try {
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException ex) {
            return null;
        }
    }

    /** Scales img to fill w x h (cropping the overflow) with softly rounded corners. */
    static BufferedImage cover(BufferedImage img, int w, int h, int arc) {
        BufferedImage tmp = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = Ui.smooth(tmp.getGraphics());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        double s = Math.max((double) w / img.getWidth(), (double) h / img.getHeight());
        int dw = (int) Math.round(img.getWidth() * s), dh = (int) Math.round(img.getHeight() * s);
        g.drawImage(img, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
        g.dispose();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);   // cut smooth rounded corners
        Graphics2D m = Ui.smooth(out.getGraphics());
        m.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
        m.setComposite(AlphaComposite.SrcIn);
        m.drawImage(tmp, 0, 0, null);
        m.dispose();
        return out;
    }

    /**
     * Turns a chosen picture file into the bytes stored in the database.
     * A picture that is exactly 131 x 150 is ready-made POS card art and is kept as PNG untouched.
     * Anything else is shrunk to fit 400 x 400 and saved as a JPEG.
     */
    static byte[] prepareImage(File file) throws IOException {
        BufferedImage src = ImageIO.read(file);
        if (src == null) throw new IOException("That file is not a picture the program can read.");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        if (src.getWidth() == 131 && src.getHeight() == 150) {
            ImageIO.write(src, "png", bos);
            return bos.toByteArray();
        }
        double s = Math.min(1.0, Math.min((double) MAX_PHOTO_SIDE / src.getWidth(),
                (double) MAX_PHOTO_SIDE / src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * s));
        int h = Math.max(1, (int) Math.round(src.getHeight() * s));
        if (w == 131 && h == 150) w++;                // never look like ready-made card art by accident
        BufferedImage rgb = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.85f);
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bos)) {
            writer.setOutput(out);
            writer.write(null, new IIOImage(rgb, null, null), param);
        } finally {
            writer.dispose();
        }
        return bos.toByteArray();
    }

    // ---------------------------------------------------------------- state

    private final Db db;
    private final User user;
    private final Runnable onLogout;
    private final List<Product> all = new ArrayList<>();
    private final ProductModel model = new ProductModel();
    private final javax.swing.Timer refreshTimer;

    private JTable table;
    private RoundField searchField;
    private Ui.Tag sync;
    private JLabel footerCount, footerTotal, footerSynced;
    private SummaryCard cardProducts, cardLow, cardValue, cardCategories;
    private final Map<String, Btn> filterButtons = new LinkedHashMap<>();
    private Btn lowButton;

    private String categoryFilter = "All";
    private boolean lowOnly = false;
    private int maxQty = 1;                            // scale for the stock bars

    private boolean refreshing = false, refreshAgain = false;
    private String lastSignature = null;

    public InventoryPanel(Db db, User user, Runnable onLogout) {
        super(new BorderLayout());
        this.db = db;
        this.user = user;
        this.onLogout = onLogout;
        setBackground(Ui.BG);

        add(createHeader(), BorderLayout.NORTH);

        JPanel main = new JPanel(new BorderLayout(0, 20));
        main.setOpaque(false);
        main.setBorder(new EmptyBorder(22, 28, 20, 28));
        main.add(createCards(), BorderLayout.NORTH);
        main.add(createInventory(), BorderLayout.CENTER);
        add(main, BorderLayout.CENTER);

        refresh();
        refreshTimer = new javax.swing.Timer(REFRESH_MS, e -> refresh());
        refreshTimer.start();
    }

    /** Stops the 10-second refresh (called when the window closes or the user logs out). */
    void stop() {
        if (refreshTimer != null) refreshTimer.stop();
    }

    // ---------------------------------------------------------------- layout

    private JPanel createHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Ui.WHITE);
        header.setBorder(new javax.swing.border.MatteBorder(0, 0, 1, 0, Ui.BORDER));
        header.setPreferredSize(new Dimension(100, 76));

        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 16));
        brand.setOpaque(false);
        JLabel logo = new JLabel() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Ui.smooth(g);
                g2.setColor(Ui.PINK);
                g2.fill(new Ellipse2D.Float(0, 0, getWidth() - 1, getHeight() - 1));
                g2.setColor(Color.WHITE);
                g2.setFont(Ui.serif(15f));
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString("SB", (getWidth() - fm.stringWidth("SB")) / 2f, (getHeight() - fm.getHeight()) / 2f + fm.getAscent());
                g2.dispose();
            }
        };
        logo.setPreferredSize(new Dimension(42, 42));

//        JLabel name = new JLabel("<html><span style='font-size:15px'><b>Sugar Boo</b></span> "
//                + "<span style='font-size:9px;color:#F73069'><b>ATELIER</b></span>"
//                + "<br><span style='font-size:9px;color:#F73069'><b>WOMENJIN \u2022 EST. 2026</b></span></html>");
//        name.setFont(Ui.serif(15f));
//        name.setForeground(Ui.TEXT);

        JLabel title = new JLabel("Sugar Boo Inventory");
        title.setFont(Ui.serif(21f));
        title.setForeground(Ui.TEXT);

        sync = new Ui.Tag();
        setSyncState(null);

        brand.add(logo);
//      brand.add(name);
        brand.add(divider());
        brand.add(title);
        brand.add(sync);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 18));
        right.setOpaque(false);
        Btn export = Btn.outline("Export CSV", Ui.PINK);
        export.addActionListener(e -> exportCsv());
        right.add(export);
        if (user.role.canManageUsers()) {
            Btn users = Btn.outline("Users", Ui.PINK);
            users.addActionListener(e -> new UsersDialog((Frame) SwingUtilities.getWindowAncestor(this), db, user).setVisible(true));
            right.add(users);
        }
        right.add(createUserChip());
        Btn logout = Btn.outline("Log out", Ui.DARK_PINK);
        logout.addActionListener(e -> logout());
        right.add(logout);

        header.add(brand, BorderLayout.CENTER);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JComponent divider() {
        JComponent d = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Ui.BORDER);
                g.fillRect(0, 0, 2, getHeight());
            }
        };
        d.setPreferredSize(new Dimension(2, 38));
        return d;
    }

    private JComponent createUserChip() {
        RoundPanel chip = new RoundPanel(Ui.PALE_PINK, Ui.BORDER, 40);
        chip.setLayout(new FlowLayout(FlowLayout.LEFT, 8, 4));
        chip.add(new Ui.Avatar(user.fullName, 30));
        JLabel who = new JLabel("<html><b>" + esc(user.fullName) + "</b><br><span style='font-size:9px;color:#8B9DB8'>"
                + esc(user.role.label) + " \u00B7 Change password</span></html>");
        who.setFont(Ui.font(Font.PLAIN, 12f));
        who.setForeground(Ui.TEXT);
        chip.add(who);
        chip.add(Box.createHorizontalStrut(4));
        chip.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        chip.setToolTipText("Click to change your password");
        chip.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                ChangePasswordDialog.show(InventoryPanel.this, db, user, false);
            }
        });
        return chip;
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void logout() {
        int ok = JOptionPane.showConfirmDialog(this, "Log out of " + user.fullName + "?", "Log out",
                JOptionPane.YES_NO_OPTION);
        if (ok != JOptionPane.YES_OPTION) return;
        db.setActor(null);
        stop();
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w != null) w.dispose();
        onLogout.run();
    }

    /** ok = true: connected, false: offline, null: first load. */
    private void setSyncState(Boolean ok) {
        if (ok == null) sync.set("Connecting...", Ui.MUTED, Ui.PALE_PINK, Ui.BORDER, true);
        else if (ok) sync.set("Live Sync", Ui.GREEN, Ui.GREEN_BG, Ui.GREEN_LINE, true);
        else sync.set("Offline", Ui.RED, Ui.RED_BG, new Color(250, 190, 195), true);
        sync.setToolTipText(ok == null || ok ? "Reads from MongoDB Atlas every 10 seconds"
                : "Cannot reach MongoDB Atlas. Showing the last data received; retrying every 10 seconds.");
    }

    private JPanel createCards() {
        JPanel cards = new JPanel(new GridLayout(1, 4, 16, 0));
        cards.setOpaque(false);
        cards.setPreferredSize(new Dimension(100, 138));
        cardProducts = new SummaryCard("TOTAL PRODUCTS", false);
        cardLow = new SummaryCard("LOW / OUT OF STOCK", false);
        cardValue = new SummaryCard("INVENTORY VALUE", true);
        cardCategories = new SummaryCard("ACTIVE CATEGORIES", false);
        cards.add(cardProducts);
        cards.add(cardLow);
        cards.add(cardValue);
        cards.add(cardCategories);
        return cards;
    }

    private JPanel createInventory() {
        RoundPanel panel = new RoundPanel(Ui.WHITE, Ui.BORDER, 24);
        panel.setLayout(new BorderLayout());
        panel.add(createToolbar(), BorderLayout.NORTH);
        panel.add(createTable(), BorderLayout.CENTER);
        panel.add(createFooter(), BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createToolbar() {
        JPanel toolbar = new JPanel(new BorderLayout(12, 0));
        toolbar.setOpaque(false);
        toolbar.setBorder(new EmptyBorder(18, 20, 16, 20));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);

        searchField = new RoundField(14, true);
        searchField.setPlaceholder("Search SKU, name or category");
        searchField.setPreferredSize(new Dimension(310, 38));
        searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { applyFilters(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { applyFilters(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        left.add(searchField);
        left.add(Box.createHorizontalStrut(6));

        for (String category : new String[]{"All", "Pastry", "Drink", "Dessert"}) {
            Btn filter = Btn.outline(category, Ui.TEXT).onColor(Ui.PINK);
            filter.setPreferredSize(new Dimension(filter.getPreferredSize().width, 34));
            filter.addActionListener(e -> {
                categoryFilter = category;
                lowOnly = false;
                applyFilters();
            });
            filterButtons.put(category, filter);
            left.add(filter);
        }

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);

        Btn add = Btn.primary("+ Add Product");
        add.addActionListener(e -> showProductDialog(null));
        lowButton = Btn.outline("Low Stock", Ui.ORANGE);
        lowButton.addActionListener(e -> {
            lowOnly = !lowOnly;
            applyFilters();
        });
        Btn history = Btn.icon(Glyph.HISTORY, Ui.PINK, Ui.WHITE, Ui.BORDER, "Stock history of the selected product");
        history.addActionListener(e -> showHistory());
        Btn delete = Btn.icon(Glyph.TRASH, Ui.RED, Ui.WHITE, Ui.BORDER,
                user.role.canDeleteProducts() ? "Delete the selected product" : "Only an Admin can delete products");
        delete.setEnabled(user.role.canDeleteProducts());
        delete.addActionListener(e -> deleteSelected());

        actions.add(add);
        actions.add(lowButton);
        actions.add(history);
        actions.add(delete);

        toolbar.add(left, BorderLayout.CENTER);
        toolbar.add(actions, BorderLayout.EAST);
        return toolbar;
    }

    private JScrollPane createTable() {
        table = new JTable(model);
        table.setShowGrid(false);
        table.setRowHeight(62);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setDefaultRenderer(Object.class, new Cell());

        JTableHeader header = table.getTableHeader();
        header.setPreferredSize(new Dimension(100, 42));
        header.setReorderingAllowed(false);
        header.setDefaultRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel,
                                                                    boolean foc, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, false, false, r, c);
                l.setOpaque(true);
                l.setBackground(new Color(255, 245, 248));
                l.setForeground(new Color(120, 85, 100));
                l.setFont(Ui.font(Font.BOLD, 10.5f));
                l.setBorder(new EmptyBorder(0, 12, 0, 12));
                l.setHorizontalAlignment(c == 3 ? SwingConstants.RIGHT
                        : (c == 0 || c == 1) ? SwingConstants.LEFT : SwingConstants.CENTER);
                return l;
            }
        });

        int[] widths = {90, 250, 100, 100, 90, 90, 130, 130, 120};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);

        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint()), col = table.columnAtPoint(e.getPoint());
                if (row < 0) return;
                if (col == ACTIONS) {
                    int idx = actionAt(e.getPoint(), row);
                    if (idx >= 0) {
                        table.setRowSelectionInterval(row, row);
                        Product p = model.getProduct(row);
                        if (idx == 0) showProductDialog(p);
                        else changeStock(p, idx == 1);
                    }
                } else if (e.getClickCount() == 2) {
                    showProductDialog(model.getProduct(row));
                }
            }
        });
        table.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override public void mouseMoved(java.awt.event.MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                boolean overAction = row >= 0 && table.columnAtPoint(e.getPoint()) == ACTIONS
                        && actionAt(e.getPoint(), row) >= 0;
                table.setCursor(Cursor.getPredefinedCursor(overAction ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            }
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setColumnHeaderView(table.getTableHeader());
        Ui.slim(scroll);
        scroll.getViewport().setBackground(Ui.WHITE);
        return scroll;
    }

    private JPanel createFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.setBorder(new javax.swing.border.CompoundBorder(
                new javax.swing.border.MatteBorder(1, 0, 0, 0, Ui.BORDER), new EmptyBorder(14, 22, 14, 22)));

        footerCount = new JLabel("Showing: 0 products");
        footerCount.setForeground(Ui.MUTED);
        footerCount.setFont(Ui.font(Font.PLAIN, 12f));
        footerTotal = new JLabel("Aggregate Value: " + Ui.peso(0));
        footerTotal.setForeground(Ui.DARK_PINK);
        footerTotal.setFont(Ui.font(Font.BOLD, 12f));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 18, 0));
        left.setOpaque(false);
        left.add(footerCount);
        left.add(footerTotal);

        footerSynced = new JLabel("Not synced yet");
        footerSynced.setForeground(Ui.MUTED);
        footerSynced.setFont(Ui.font(Font.PLAIN, 12f));

        footer.add(left, BorderLayout.WEST);
        footer.add(footerSynced, BorderLayout.EAST);
        return footer;
    }

    // ---------------------------------------------------------------- table

    private static final int SKU = 0, PRODUCT = 1, CATEGORY = 2, PRICE = 3, QTY = 4, REORDER = 5, STOCK = 6,
            STATUS = 7, ACTIONS = 8;
    private static final int ACTION_SIZE = 28, ACTION_GAP = 6;

    private static Rectangle actionRect(int i, Rectangle cell) {
        int total = 3 * ACTION_SIZE + 2 * ACTION_GAP;
        int x = cell.x + (cell.width - total) / 2 + i * (ACTION_SIZE + ACTION_GAP);
        return new Rectangle(x, cell.y + (cell.height - ACTION_SIZE) / 2, ACTION_SIZE, ACTION_SIZE);
    }

    /** Which of the three row icons (0 edit, 1 stock in, 2 stock out) is under the point, or -1. */
    private int actionAt(Point p, int row) {
        Rectangle cell = table.getCellRect(row, ACTIONS, false);
        for (int i = 0; i < 3; i++) if (actionRect(i, cell).contains(p)) return i;
        return -1;
    }

    class ProductModel extends AbstractTableModel {
        final String[] columns = {"SKU", "PRODUCT ITEM", "CATEGORY", "PRICE", "QUANTITY", "REORDER AT",
                "STOCK LEVEL", "STATUS", "ACTIONS"};
        final List<Product> visible = new ArrayList<>();

        public int getRowCount() { return visible.size(); }
        public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int col) { return columns[col]; }
        public Object getValueAt(int row, int col) { return visible.get(row); }
        Product getProduct(int row) { return visible.get(row); }

        void update(List<Product> result) {
            visible.clear();
            visible.addAll(result);
            fireTableDataChanged();
        }
    }

    /** Draws every cell by hand (one component for all columns), so the look is exactly controlled. */
    class Cell extends JComponent implements TableCellRenderer {
        private Product p;
        private int col;
        private boolean selected;

        public Component getTableCellRendererComponent(JTable t, Object value, boolean sel, boolean focus,
                                                       int row, int c) {
            p = (Product) value;
            col = c;
            selected = sel;
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (p == null) return;
            Graphics2D g2 = Ui.smooth(g);
            int w = getWidth(), h = getHeight(), cy = h / 2;
            g2.setColor(selected ? new Color(255, 246, 249) : Ui.WHITE);
            g2.fillRect(0, 0, w, h);
            g2.setColor(new Color(255, 236, 242));
            g2.fillRect(0, h - 1, w, 1);

            switch (col) {
                case SKU:
                    g2.setFont(Ui.mono(11.5f));
                    g2.setColor(Ui.DARK_PINK);
                    g2.drawString(p.sku, 12, cy + g2.getFontMetrics().getAscent() / 2 - 1);
                    break;
                case PRODUCT:
                    paintProduct(g2, w, h);
                    break;
                case CATEGORY:
                    Color fg = p.category.equals("Pastry") ? Ui.DARK_PINK
                            : p.category.equals("Dessert") ? new Color(180, 110, 0) : new Color(85, 75, 220);
                    Color bg = p.category.equals("Pastry") ? new Color(255, 238, 243)
                            : p.category.equals("Dessert") ? new Color(255, 245, 214) : new Color(238, 236, 255);
                    Ui.pill(g2, p.category, Ui.font(Font.PLAIN, 11f), fg, bg, null, false, w / 2, cy, 0);
                    break;
                case PRICE:
                    g2.setFont(Ui.font(Font.BOLD, 12.5f));
                    g2.setColor(Ui.TEXT);
                    String price = Ui.peso(p.price);
                    int priceX = w - 12 - g2.getFontMetrics().stringWidth(price);
                    g2.drawString(price, priceX, cy + g2.getFontMetrics().getAscent() / 2 - 1);
                    if (p.sizes.size() > 1) {                        // several sizes: this is the smallest price
                        g2.setFont(Ui.font(Font.PLAIN, 10f));
                        g2.setColor(Ui.MUTED);
                        g2.drawString("from", priceX - 4 - g2.getFontMetrics().stringWidth("from"),
                                cy + g2.getFontMetrics().getAscent() / 2 - 1);
                    }
                    break;
                case QTY:
                    centerText(g2, String.valueOf(p.quantity), Ui.font(Font.BOLD, 14f), Ui.TEXT, w / 2, cy - 2);
                    centerText(g2, "units", Ui.font(Font.PLAIN, 9.5f), Ui.MUTED, w / 2, cy + 13);
                    break;
                case REORDER:
                    centerText(g2, String.valueOf(p.reorder), Ui.font(Font.PLAIN, 12f), Ui.MUTED, w / 2, cy + 4);
                    break;
                case STOCK:
                    int bw = Math.min(100, w - 24), x = (w - bw) / 2, y = cy - 3;
                    g2.setColor(new Color(255, 228, 236));
                    g2.fill(new RoundRectangle2D.Float(x, y, bw, 6, 6, 6));
                    int filled = p.quantity <= 0 ? 0
                            : Math.min(bw, Math.max(6, p.quantity * bw / Math.max(1, maxQty)));
                    g2.setColor(p.outOfStock() ? Ui.RED : (p.lowStock() ? Ui.ORANGE : Ui.PINK));
                    if (filled > 0) g2.fill(new RoundRectangle2D.Float(x, y, filled, 6, 6, 6));
                    break;
                case STATUS:
                    String s = p.status();
                    Color c = s.equals("OUT") ? Ui.RED : (s.equals("LOW") ? Ui.ORANGE : Ui.GREEN);
                    Color pbg = s.equals("OUT") ? Ui.RED_BG : (s.equals("LOW") ? Ui.ORANGE_BG : Ui.GREEN_BG);
                    Color pline = s.equals("OUT") ? new Color(250, 190, 195)
                            : (s.equals("LOW") ? new Color(250, 220, 150) : Ui.GREEN_LINE);
                    Ui.pill(g2, s.equals("OUT") ? "OUT OF STOCK" : s, Ui.font(Font.BOLD, 10.5f), c, pbg, pline,
                            true, w / 2, cy, 0);
                    break;
                default:
                    Rectangle cell = new Rectangle(0, 0, w, h);
                    actionButton(g2, actionRect(0, cell), Glyph.EDIT, Ui.PINK, new Color(255, 238, 243), Ui.BORDER);
                    actionButton(g2, actionRect(1, cell), Glyph.PLUS, Ui.GREEN, Ui.GREEN_BG, Ui.GREEN_LINE);
                    actionButton(g2, actionRect(2, cell), Glyph.MINUS, Ui.ORANGE, Ui.ORANGE_BG, new Color(250, 220, 150));
            }
            g2.dispose();
        }

        private void paintProduct(Graphics2D g2, int w, int h) {
            int tile = 40, x = 12, y = (h - tile) / 2;
            if (p.thumb != null) {
                g2.drawImage(p.thumb, x, y, null);
            } else {
                g2.setColor(Ui.PALE_PINK);
                g2.fill(new RoundRectangle2D.Float(x, y, tile, tile, 12, 12));
                centerText(g2, p.name.isEmpty() ? "?" : p.name.substring(0, 1).toUpperCase(Locale.ROOT),
                        Ui.serif(16f), Ui.PINK, x + tile / 2, y + tile / 2 + 6);
            }
            int tx = x + tile + 12, max = w - tx - 8;
            g2.setFont(Ui.font(Font.BOLD, 12.5f));
            g2.setColor(Ui.TEXT);
            g2.drawString(fit(g2, p.name, max), tx, h / 2 - 3);
            g2.setFont(Ui.font(Font.PLAIN, 10.5f));
            g2.setColor(Ui.MUTED);
            g2.drawString(fit(g2, p.description, max), tx, h / 2 + 13);
        }

        private String fit(Graphics2D g2, String s, int max) {
            FontMetrics fm = g2.getFontMetrics();
            if (fm.stringWidth(s) <= max) return s;
            while (s.length() > 1 && fm.stringWidth(s + "...") > max) s = s.substring(0, s.length() - 1);
            return s + "...";
        }

        private void centerText(Graphics2D g2, String s, Font f, Color c, int cx, int baseline) {
            g2.setFont(f);
            g2.setColor(c);
            g2.drawString(s, cx - g2.getFontMetrics().stringWidth(s) / 2, baseline);
        }

        private void actionButton(Graphics2D g2, Rectangle r, Glyph gl, Color fg, Color bg, Color line) {
            g2.setColor(bg);
            g2.fill(new RoundRectangle2D.Float(r.x, r.y, r.width, r.height, 9, 9));
            g2.setColor(line);
            g2.setStroke(new BasicStroke(1.1f));
            g2.draw(new RoundRectangle2D.Float(r.x + 0.5f, r.y + 0.5f, r.width - 1, r.height - 1, 9, 9));
            Ui.drawGlyph(g2, gl, r.x + r.width / 2f, r.y + r.height / 2f, fg);
        }
    }

    /** One of the four summary tiles at the top. */
    static class SummaryCard extends RoundPanel {
        private final boolean featured;
        private final JLabel number = new JLabel("-"), detail = new JLabel(" "), note = new JLabel(" ");

        SummaryCard(String heading, boolean featured) {
            super(featured ? Ui.PINK : Ui.WHITE, featured ? Ui.PINK : Ui.BORDER, 22);
            this.featured = featured;
            setLayout(new BorderLayout(0, 6));
            setBorder(new EmptyBorder(18, 22, 14, 22));

            JLabel title = new JLabel(heading);
            title.setFont(Ui.font(Font.BOLD, 11.5f));
            title.setForeground(featured ? Ui.WHITE : Ui.MUTED);

            number.setFont(Ui.font(Font.BOLD, 30f));
            number.setForeground(featured ? Ui.WHITE : Ui.TEXT);
            detail.setFont(Ui.font(Font.PLAIN, 12f));
            detail.setForeground(featured ? Ui.WHITE : Ui.MUTED);
            note.setFont(Ui.font(Font.PLAIN, 11.5f));

            number.setBorder(new EmptyBorder(0, 0, 0, 10));
            JPanel middle = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            middle.setOpaque(false);
            middle.add(number);
            middle.add(detail);

            add(title, BorderLayout.NORTH);
            add(middle, BorderLayout.CENTER);
            add(note, BorderLayout.SOUTH);
        }

        void set(String value, String detailText, String noteText, Color noteColor) {
            number.setText(value);
            detail.setText(detailText.isEmpty() ? " " : detailText);
            note.setText(noteText.isEmpty() ? " " : noteText);
            note.setForeground(featured ? Ui.WHITE : noteColor);
        }
    }

    // ---------------------------------------------------------------- loading and filtering

    /** Reads the products from Atlas in the background. Calls made meanwhile are merged into one rerun. */
    private void refresh() {
        if (refreshing) {
            refreshAgain = true;
            return;
        }
        refreshing = true;
        new SwingWorker<List<Product>, Void>() {
            @Override protected List<Product> doInBackground() {
                List<Product> list = new ArrayList<>();
                for (Document d : db.findProducts()) list.add(toProduct(d));
                return list;
            }

            @Override protected void done() {
                refreshing = false;
                try {
                    List<Product> list = get();
                    StringBuilder sig = new StringBuilder();
                    for (Product p : list) sig.append(p.signature());
                    if (!sig.toString().equals(lastSignature)) {
                        lastSignature = sig.toString();
                        all.clear();
                        all.addAll(list);
                        applyFilters();
                    }
                    setSyncState(true);
                    footerSynced.setText("Last synced: " + new SimpleDateFormat("hh:mm:ss a").format(new Date()));
                } catch (Exception ex) {
                    setSyncState(false);
                }
                if (refreshAgain) {
                    refreshAgain = false;
                    refresh();
                }
            }
        }.execute();
    }

    private void applyFilters() {
        String selectedSku = null;
        int row = table == null ? -1 : table.getSelectedRow();
        if (row >= 0 && row < model.getRowCount()) selectedSku = model.getProduct(row).sku;

        String query = searchField == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        List<Product> result = new ArrayList<>();
        double shownValue = 0;
        for (Product p : all) {
            boolean matchesSearch = query.isEmpty()
                    || p.name.toLowerCase(Locale.ROOT).contains(query)
                    || p.sku.toLowerCase(Locale.ROOT).contains(query)
                    || p.description.toLowerCase(Locale.ROOT).contains(query)
                    || p.category.toLowerCase(Locale.ROOT).contains(query);
            boolean matchesCategory = categoryFilter.equals("All") || p.category.equalsIgnoreCase(categoryFilter);
            boolean matchesStock = !lowOnly || p.lowStock();
            if (matchesSearch && matchesCategory && matchesStock) {
                result.add(p);
                shownValue += p.value();
            }
        }

        maxQty = 1;
        for (Product p : all) maxQty = Math.max(maxQty, p.quantity);

        model.update(result);
        if (selectedSku != null) {
            for (int i = 0; i < result.size(); i++) {
                if (result.get(i).sku.equals(selectedSku)) {
                    table.setRowSelectionInterval(i, i);
                    break;
                }
            }
        }

        footerCount.setText("Showing: " + result.size() + " of " + all.size() + " products");
        footerTotal.setText("Aggregate Value: " + Ui.peso(shownValue));
        refreshButtons();
        refreshCards();
    }

    private void refreshButtons() {
        for (Map.Entry<String, Btn> e : filterButtons.entrySet()) {
            e.getValue().setOn(e.getKey().equals(categoryFilter) && !lowOnly);
        }
        lowButton.setOn(lowOnly);
    }

    private void refreshCards() {
        double total = 0;
        int low = 0, out = 0;
        TreeSet<String> categories = new TreeSet<>();
        for (Product p : all) {
            total += p.value();
            if (!p.category.isEmpty()) categories.add(p.category);
            if (p.outOfStock()) out++;
            if (p.lowStock()) low++;
        }
        cardProducts.set(String.valueOf(all.size()), "items listed", "Shared with the POS", Ui.GREEN);
        cardLow.set(String.valueOf(low), low == 0 ? "Healthy level" : (out + " out of stock"),
                "Based on each product's reorder level", low == 0 ? Ui.GREEN : Ui.ORANGE);
        cardValue.set(Ui.peso(total), "", "Current on-shelf valuation", Ui.WHITE);
        cardCategories.set(String.valueOf(categories.size()), "Departments", String.join("  /  ", categories), Ui.PINK);
    }

    // ---------------------------------------------------------------- database actions

    /** Runs a database call in the background, then calls onDone on the screen thread and refreshes. */
    private <T> void runDb(String errorPrefix, Callable<T> work, Consumer<T> onDone) {
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception {
                return work.call();
            }

            @Override protected void done() {
                try {
                    T result = get();
                    if (onDone != null) onDone.accept(result);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(InventoryPanel.this,
                            errorPrefix + "\n" + cause.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                }
                refresh();
            }
        }.execute();
    }

    private Product selectedProduct() {
        int row = table.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Select a product row first.");
            return null;
        }
        return model.getProduct(table.convertRowIndexToModel(row));
    }

    private void deleteSelected() {
        if (!user.role.canDeleteProducts()) return;             // double check: the button is already disabled
        Product p = selectedProduct();
        if (p == null) return;
        int answer = JOptionPane.showConfirmDialog(this,
                "Delete " + p.name + " (" + p.sku + ")?\n"
                + "It will disappear from the POS menu. Past orders keep their own copy of the name and price.",
                "Confirm deletion", JOptionPane.YES_NO_OPTION);
        if (answer != JOptionPane.YES_OPTION) return;
        runDb("Could not delete the product.", () -> { db.deleteProduct(p.sku); return true; }, null);
    }

    private static JLabel label(String t) {
        JLabel l = new JLabel(t);
        l.setFont(Ui.font(Font.BOLD, 12f));
        l.setForeground(Ui.TEXT);
        return l;
    }

    private void showProductDialog(Product existing) {
        boolean editing = existing != null;

        RoundField sku = new RoundField(editing ? existing.sku : "");
        RoundField name = new RoundField(editing ? existing.name : "");
        RoundField description = new RoundField(editing ? existing.description : "");
        RoundField price = new RoundField(editing ? String.valueOf(existing.price) : "");
        RoundField quantity = new RoundField("0");
        RoundField reorder = new RoundField(editing ? String.valueOf(existing.reorder) : "5");

        // category: three pills
        String[] category = {editing && !existing.category.isEmpty() ? existing.category : CATEGORIES[0]};
        JPanel catRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        catRow.setOpaque(false);
        List<Btn> catButtons = new ArrayList<>();
        for (String c : CATEGORIES) {
            Btn b = Btn.outline(c, Ui.TEXT).onColor(Ui.PINK);
            b.setPreferredSize(new Dimension(b.getPreferredSize().width, 34));
            b.setOn(c.equalsIgnoreCase(category[0]));
            b.addActionListener(ev -> {
                category[0] = c;
                for (Btn o : catButtons) o.setOn(o == b);
            });
            catButtons.add(b);
            catRow.add(b);
        }
        if (editing) {
            sku.setEditable(false);
            sku.setToolTipText("The SKU cannot be changed because the POS and order history use it.");
            if (!user.role.canChangePrice()) {
                price.setEditable(false);
                price.setToolTipText("Only an Admin can change prices.");
            }
        }

        JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
        form.add(label("SKU:"));
        form.add(sku);
        form.add(label("Product name:"));
        form.add(name);
        form.add(label("Description:"));
        form.add(description);
        form.add(label("Category:"));
        form.add(catRow);
        form.add(label(editing && !user.role.canChangePrice() ? "Price (PHP) - Admin only:" : "Price (PHP):"));
        form.add(price);
        if (editing) {
            form.add(label("Quantity:"));
            JLabel q = new JLabel(existing.quantity + "   (use the + / - buttons on the row)");
            q.setForeground(Ui.MUTED);
            form.add(q);
        } else {
            form.add(label("Starting quantity:"));
            form.add(quantity);
        }
        form.add(label("Reorder at:"));
        form.add(reorder);

        // sizes (optional): a drink can have Small / Large / Jumbo prices; stock stays one number
        boolean canEditSizes = !editing || user.role.canChangePrice();
        JCheckBox hasSizes = new JCheckBox("This product has sizes (for example Small / Large / Jumbo)");
        hasSizes.setOpaque(false);
        hasSizes.setFont(Ui.font(Font.BOLD, 12f));
        hasSizes.setForeground(Ui.TEXT);
        if (!canEditSizes) hasSizes.setToolTipText("Only an Admin can change prices and sizes.");
        RoundField[] sizeName = new RoundField[3], sizePrice = new RoundField[3];
        String[] sizeDefaults = {"Small", "Large", "Jumbo"};
        JPanel sizeGrid = new JPanel(new GridLayout(0, 2, 10, 8));
        sizeGrid.setOpaque(false);
        sizeGrid.add(label("Size name"));
        sizeGrid.add(label("Price (PHP)"));
        for (int i = 0; i < 3; i++) {
            boolean has = editing && i < existing.sizes.size();
            sizeName[i] = new RoundField(has ? existing.sizes.get(i).label : "");
            sizePrice[i] = new RoundField(has ? String.valueOf(existing.sizes.get(i).price) : "");
            sizeGrid.add(sizeName[i]);
            sizeGrid.add(sizePrice[i]);
        }
        final String priceTip = price.getToolTipText();
        Runnable syncSizes = () -> {
            boolean on = hasSizes.isSelected();
            for (int i = 0; i < 3; i++) {
                sizeName[i].setEnabled(on && canEditSizes);
                sizePrice[i].setEnabled(on && canEditSizes);
                if (on && sizeName[i].getText().isEmpty() && sizePrice[i].getText().isEmpty()) sizeName[i].setText(sizeDefaults[i]);
            }
            price.setEnabled(!on);
            price.setToolTipText(on ? "The product price is the smallest size price." : priceTip);
        };
        hasSizes.addActionListener(e -> syncSizes.run());
        hasSizes.setSelected(editing && existing.sizes.size() > 1);
        hasSizes.setEnabled(canEditSizes);
        syncSizes.run();
        JPanel sizesBox = new JPanel(new BorderLayout(0, 8));
        sizesBox.setOpaque(false);
        sizesBox.setBorder(new EmptyBorder(14, 0, 0, 0));
        sizesBox.add(hasSizes, BorderLayout.NORTH);
        sizesBox.add(sizeGrid, BorderLayout.CENTER);

        // photo chooser
        byte[][] chosen = new byte[1][];                  // chosen[0] = new photo bytes, null = unchanged
        JLabel preview = new JLabel("No photo", SwingConstants.CENTER);
        preview.setPreferredSize(new Dimension(96, 96));
        preview.setBorder(new javax.swing.border.LineBorder(Ui.BORDER, 1, true));
        preview.setForeground(Ui.MUTED);
        if (editing && existing.thumb != null) {
            preview.setText("");
            preview.setIcon(new ImageIcon(existing.thumb));
        }
        JLabel photoNote = new JLabel(editing ? "Leave as is to keep the current photo." : "Optional.");
        photoNote.setForeground(Ui.MUTED);
        Btn choose = Btn.outline("Choose image...", Ui.PINK);
        choose.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setFileFilter(new FileNameExtensionFilter("Pictures (png, jpg, gif)", "png", "jpg", "jpeg", "gif"));
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
            try {
                byte[] bytes = prepareImage(fc.getSelectedFile());
                BufferedImage img = decode(bytes);
                chosen[0] = bytes;
                preview.setText("");
                preview.setIcon(new ImageIcon(cover(img, 96, 96, 16)));
                photoNote.setText(fc.getSelectedFile().getName() + "  (" + Math.max(1, bytes.length / 1024) + " KB)");
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Image", JOptionPane.WARNING_MESSAGE);
            }
        });
        JPanel photoText = new JPanel(new GridLayout(0, 1, 0, 6));
        photoText.setOpaque(false);
        photoText.add(choose);
        photoText.add(photoNote);
        JPanel photoRow = new JPanel(new BorderLayout(12, 0));
        photoRow.setOpaque(false);
        photoRow.setBorder(new EmptyBorder(14, 0, 0, 0));
        photoRow.add(preview, BorderLayout.WEST);
        JPanel photoRight = new JPanel(new BorderLayout());
        photoRight.setOpaque(false);
        photoRight.add(photoText, BorderLayout.NORTH);
        photoRow.add(photoRight, BorderLayout.CENTER);

        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(new EmptyBorder(8, 8, 8, 8));
        content.add(form, BorderLayout.NORTH);
        JPanel lower = new JPanel(new BorderLayout());
        lower.setOpaque(false);
        lower.add(sizesBox, BorderLayout.NORTH);
        lower.add(photoRow, BorderLayout.CENTER);
        content.add(lower, BorderLayout.CENTER);
        content.setPreferredSize(new Dimension(560, 680));
        JScrollPane scroller = new JScrollPane(content, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroller.setBorder(BorderFactory.createEmptyBorder());
        scroller.getVerticalScrollBar().setUnitIncrement(20);
        scroller.setPreferredSize(new Dimension(590, 560));      // fits a 768-pixel-high screen; scrolls if needed

        while (true) {
            int answer = JOptionPane.showConfirmDialog(this, scroller,
                    editing ? "Edit Product" : "Add Product", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) return;

            String newSku = sku.getText().trim().toUpperCase(Locale.ROOT);
            String newName = name.getText().trim();
            String newDescription = description.getText().trim();
            String newCategory = category[0];
            double newPrice;
            int newQuantity, newReorder;
            final List<Document> newSizes = new ArrayList<>();
            try {
                if (newSku.isEmpty() || newName.isEmpty()) {
                    throw new IllegalArgumentException("SKU and product name are required.");
                }
                if (newSku.matches(".*\\s.*")) {
                    throw new IllegalArgumentException("The SKU cannot contain spaces.");
                }
                if (hasSizes.isSelected()) {
                    Set<String> seen = new HashSet<>();
                    double smallest = Double.MAX_VALUE;
                    for (int i = 0; i < 3; i++) {
                        String lb = sizeName[i].getText().trim(), pr = sizePrice[i].getText().trim();
                        if (lb.isEmpty() && pr.isEmpty()) continue;
                        if (lb.isEmpty() || pr.isEmpty()) throw new IllegalArgumentException("Each size needs a name and a price.");
                        if (lb.length() > 12) throw new IllegalArgumentException("A size name can have at most 12 characters.");
                        double sp = Double.parseDouble(pr);
                        if (!Double.isFinite(sp) || sp < 0) throw new IllegalArgumentException("Size prices cannot be negative.");
                        if (!seen.add(lb.toLowerCase(Locale.ROOT))) throw new IllegalArgumentException("Two sizes cannot have the same name.");
                        newSizes.add(new Document("label", lb).append("price", sp));
                        smallest = Math.min(smallest, sp);
                    }
                    if (newSizes.size() < 2) {
                        throw new IllegalArgumentException("Enter at least two sizes, or untick the box and use the normal price.");
                    }
                    newPrice = smallest;
                } else {
                    newPrice = Double.parseDouble(price.getText().trim());
                }
                newQuantity = editing ? existing.quantity : Integer.parseInt(quantity.getText().trim());
                newReorder = Integer.parseInt(reorder.getText().trim());
                if (!Double.isFinite(newPrice) || newPrice < 0 || newQuantity < 0 || newReorder < 0) {
                    throw new IllegalArgumentException("Price, quantity and reorder level cannot be negative.");
                }
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Enter valid numbers for price, quantity and reorder level.");
                continue;
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage());
                continue;
            }

            byte[] photo = chosen[0];
            if (editing) {
                // a Staff member's price field is locked, so the old price is kept (checked here too, not just in the form)
                final double savedPrice = user.role.canChangePrice() ? newPrice : existing.price;
                runDb("Could not save the changes.", () -> {
                    // sizes are prices too: a Staff member's sizes are left untouched (null = unchanged)
                    db.updateProduct(existing.sku, newName, newDescription, newCategory, savedPrice, newReorder, photo,
                            user.role.canChangePrice() ? newSizes : null);
                    return true;
                }, null);
            } else {
                runDb("Could not add the product.", () -> db.addProduct(newSku, newName, newDescription,
                        newCategory, newPrice, newQuantity, newReorder, photo, newSizes), added -> {
                    if (!added) {
                        JOptionPane.showMessageDialog(this, "The SKU \"" + newSku + "\" already exists.");
                    }
                });
            }
            return;
        }
    }

    private void changeStock(Product p, boolean stockIn) {
        RoundField qty = new RoundField("");
        RoundField note = new RoundField("");
        JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
        form.setBorder(new EmptyBorder(8, 8, 8, 8));
        form.add(label("Product:"));
        form.add(new JLabel(p.name + "  (" + p.sku + ")"));
        form.add(label("Current stock:"));
        form.add(new JLabel(String.valueOf(p.quantity)));
        form.add(label("Quantity to " + (stockIn ? "add" : "remove") + ":"));
        form.add(qty);
        form.add(label("Note (optional):"));
        form.add(note);
        form.setPreferredSize(new Dimension(520, 190));

        while (true) {
            int answer = JOptionPane.showConfirmDialog(this, form, stockIn ? "Stock In" : "Stock Out",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) return;
            int amount;
            try {
                amount = Integer.parseInt(qty.getText().trim());
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Enter a valid whole number.");
                continue;
            }
            if (amount <= 0 || amount > 1_000_000) {
                JOptionPane.showMessageDialog(this, "Enter a quantity between 1 and 1,000,000.");
                continue;
            }
            final int n = amount;
            final String text = note.getText().trim();
            runDb("Could not change the stock.",
                    () -> db.adjustStock(p.sku, stockIn ? n : -n, stockIn ? "IN" : "OUT", text),
                    ok -> {
                        if (!ok) {
                            JOptionPane.showMessageDialog(this, "Not enough stock to remove " + n + " of " + p.name
                                    + ". Stock may have just been sold at the POS.");
                        }
                    });
            return;
        }
    }

    private void showHistory() {
        Product p = selectedProduct();
        if (p == null) return;
        runDb("Could not load the history.", () -> db.history(p.sku), docs -> {
            SimpleDateFormat fmt = new SimpleDateFormat("MMM dd, yyyy hh:mm a");
            DefaultTableModel m = new DefaultTableModel(new String[]{"When", "Type", "Qty", "By", "Note"}, 0) {
                @Override public boolean isCellEditable(int r, int c) { return false; }
            };
            for (Document d : docs) {
                String type = text(d, "type");
                int q = whole(d, "quantity");
                String signed = type.equals("IN") || type.equals("VOID") || type.equals("REFUND") ? "+" + q : (type.equals("OUT") || type.equals("SALE") ? "-" + q : "" + q);
                Object when = d.get("timestamp");
                String by = text(d, "by");
                m.addRow(new Object[]{when instanceof Date ? fmt.format((Date) when) : "", type, signed,
                        by.isEmpty() ? (type.equals("SALE") || type.equals("VOID") || type.equals("REFUND") ? "POS" : "") : by, text(d, "note")});
            }
            JTable t = new JTable(m);
            t.setRowHeight(26);
            t.setShowVerticalLines(false);
            t.setGridColor(new Color(255, 235, 241));
            t.getTableHeader().setFont(Ui.font(Font.BOLD, 11f));
            int[] w = {170, 60, 60, 90, 280};
            for (int i = 0; i < w.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
            JScrollPane sp = new JScrollPane(t);
            Ui.slim(sp);
            sp.setBorder(new javax.swing.border.LineBorder(Ui.BORDER, 1, true));
            sp.setPreferredSize(new Dimension(700, 340));
            JOptionPane.showMessageDialog(this, sp, "Stock History - " + p.name + " (" + p.sku + ")",
                    JOptionPane.PLAIN_MESSAGE);
        });
    }

    // ---------------------------------------------------------------- CSV export

    private void exportCsv() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("sugar_boo_inventory.csv"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;

        File file = chooser.getSelectedFile();
        if (!file.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
            file = new File(file.getParentFile(), file.getName() + ".csv");
        }
        try (PrintWriter out = new PrintWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
            out.print('\uFEFF');                          // lets Excel read the file as UTF-8
            out.println("SKU,Product,Description,Category,Price,Quantity,Reorder At,Stock Value,Status");
            for (Product p : all) {
                out.println(csv(p.sku) + "," + csv(p.name) + "," + csv(p.description) + ","
                        + csv(p.category) + "," + String.format(Locale.US, "%.2f", p.price) + ","
                        + p.quantity + "," + p.reorder + ","
                        + String.format(Locale.US, "%.2f", p.value()) + "," + csv(p.status()));
            }
            JOptionPane.showMessageDialog(this, "CSV saved to:\n" + file.getAbsolutePath());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex.getMessage());
        }
    }

    private static String csv(String value) {
        return "\"" + (value == null ? "" : value.replace("\"", "\"\"")) + "\"";
    }
}
