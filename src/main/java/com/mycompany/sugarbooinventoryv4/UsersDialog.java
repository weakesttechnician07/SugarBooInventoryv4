package com.mycompany.sugarbooinventoryv4;

import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import org.bson.Document;

/** Admin-only window: add users, change roles, reset passwords, enable or disable accounts. */
public class UsersDialog extends JDialog {

    private final Db db;
    private final Auth.User me;
    private final List<Document> rows = new ArrayList<>();
    private final JTable table;
    private final AbstractTableModel model;

    public UsersDialog(Frame owner, Db db, Auth.User me) {
        super(owner, "Manage Users", true);
        this.db = db;
        this.me = me;
        getContentPane().setBackground(Ui.BG);
        setLayout(new BorderLayout(0, 12));
        ((JComponent) getContentPane()).setBorder(new EmptyBorder(18, 20, 18, 20));

        JLabel title = new JLabel("Users and roles");
        title.setFont(Ui.serif(22f));
        title.setForeground(Ui.TEXT);
        JLabel sub = new JLabel("Admin: everything.  Inventory Staff: products and stock, but no price changes, deleting or users.  Cashier: POS only.");
        sub.setFont(Ui.font(Font.PLAIN, 11f));
        sub.setForeground(Ui.MUTED);
        JPanel head = new JPanel(new GridLayout(0, 1, 0, 2));
        head.setOpaque(false);
        head.add(title);
        head.add(sub);
        add(head, BorderLayout.NORTH);

        model = new AbstractTableModel() {
            final String[] cols = {"USERNAME", "FULL NAME", "ROLE", "STATUS", "LAST LOGIN"};
            @Override public int getRowCount() { return rows.size(); }
            @Override public int getColumnCount() { return cols.length; }
            @Override public String getColumnName(int c) { return cols[c]; }
            @Override public Object getValueAt(int r, int c) {
                Document d = rows.get(r);
                switch (c) {
                    case 0: return d.getString("username");
                    case 1: return d.getString("fullName");
                    case 2: return Auth.Role.of(d.getString("role")).label;
                    case 3: return Boolean.TRUE.equals(d.get("active")) ? "Active" : "Disabled";
                    default:
                        Object t = d.get("lastLoginAt");
                        return t instanceof Date ? new SimpleDateFormat("MMM dd, yyyy hh:mm a").format((Date) t) : "never";
                }
            }
        };
        table = new JTable(model);
        table.setRowHeight(40);
        table.setShowVerticalLines(false);
        table.setGridColor(new Color(255, 235, 241));
        table.setSelectionBackground(Ui.PALE_PINK);
        table.setSelectionForeground(Ui.TEXT);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFont(Ui.font(Font.PLAIN, 12f));
        table.getTableHeader().setFont(Ui.font(Font.BOLD, 11f));
        table.getTableHeader().setPreferredSize(new Dimension(10, 36));
        table.getTableHeader().setReorderingAllowed(false);
        DefaultTableCellRenderer pad = new DefaultTableCellRenderer();
        pad.setBorder(new EmptyBorder(0, 12, 0, 8));
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel,
                                                                    boolean foc, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, sel, false, r, c);
                l.setBorder(new EmptyBorder(0, 12, 0, 8));
                l.setForeground(Ui.TEXT);
                if (c == 3) l.setForeground("Active".equals(v) ? Ui.GREEN : Ui.RED);
                if (c == 2) l.setForeground(Ui.DARK_PINK);
                l.setFont(Ui.font(c == 0 || c == 2 ? Font.BOLD : Font.PLAIN, 12f));
                return l;
            }
        });
        table.getTableHeader().setDefaultRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel,
                                                                    boolean foc, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, false, false, r, c);
                l.setOpaque(true);
                l.setBackground(new Color(255, 245, 248));
                l.setForeground(new Color(110, 80, 95));
                l.setFont(Ui.font(Font.BOLD, 11f));
                l.setBorder(new EmptyBorder(0, 12, 0, 8));
                return l;
            }
        });
        int[] w = {110, 200, 130, 90, 190};
        for (int i = 0; i < w.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(w[i]);

        Ui.RoundPanel card = new Ui.RoundPanel(Ui.WHITE, Ui.BORDER, 20);
        card.setLayout(new BorderLayout());
        JScrollPane sp = new JScrollPane(table);
        Ui.slim(sp);
        card.add(sp, BorderLayout.CENTER);
        add(card, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        Ui.Btn add = Ui.Btn.primary("+ Add User");
        Ui.Btn role = Ui.Btn.outline("Change Role", Ui.PINK);
        Ui.Btn reset = Ui.Btn.outline("Reset Password", Ui.PINK);
        Ui.Btn toggle = Ui.Btn.outline("Enable / Disable", Ui.ORANGE);
        Ui.Btn close = Ui.Btn.outline("Close", Ui.MUTED);
        add.addActionListener(e -> addUser());
        role.addActionListener(e -> changeRole());
        reset.addActionListener(e -> resetPassword());
        toggle.addActionListener(e -> toggleActive());
        close.addActionListener(e -> dispose());
        for (Component c : new Component[]{add, role, reset, toggle}) buttons.add(c);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(buttons, BorderLayout.WEST);
        south.add(close, BorderLayout.EAST);
        add(south, BorderLayout.SOUTH);

        setSize(760, 520);
        setLocationRelativeTo(owner);
        load();
    }

    // ---------------------------------------------------------------- actions

    private void load() {
        run("Could not load the users.", db::listUsers, list -> {
            rows.clear();
            rows.addAll(list);
            model.fireTableDataChanged();
        });
    }

    private <T> void run(String err, Callable<T> work, Consumer<T> done) {
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return work.call(); }
            @Override protected void done() {
                try {
                    T r = get();
                    if (done != null) done.accept(r);
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(UsersDialog.this, err + "\n" + c.getMessage());
                }
            }
        }.execute();
    }

    private Document selected() {
        int r = table.getSelectedRow();
        if (r < 0) {
            JOptionPane.showMessageDialog(this, "Select a user first.");
            return null;
        }
        return rows.get(r);
    }

    private JComponent rolePicker(String current, String[] holder) {
        holder[0] = current;
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        p.setOpaque(false);
        List<Ui.Btn> btns = new ArrayList<>();
        for (Auth.Role r : Auth.Role.values()) {
            Ui.Btn b = Ui.Btn.outline(r.label, Ui.PINK);
            b.setOn(r.name().equals(current));
            b.addActionListener(e -> {
                holder[0] = r.name();
                for (Ui.Btn o : btns) o.setOn(o == b);
            });
            btns.add(b);
            p.add(b);
        }
        return p;
    }

    private static JLabel lbl(String t) {
        JLabel l = new JLabel(t);
        l.setFont(Ui.font(Font.BOLD, 12f));
        return l;
    }

    private void addUser() {
        Ui.RoundField user = new Ui.RoundField(14, false), full = new Ui.RoundField(14, false);
        Ui.RoundPassword pw = new Ui.RoundPassword(), pw2 = new Ui.RoundPassword();
        String[] role = new String[1];
        JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
        form.add(lbl("Username:"));
        form.add(user);
        form.add(lbl("Full name:"));
        form.add(full);
        form.add(lbl("Role:"));
        form.add(rolePicker("STAFF", role));
        form.add(lbl("Temporary password:"));
        form.add(pw);
        form.add(lbl("Repeat password:"));
        form.add(pw2);
        form.setPreferredSize(new Dimension(560, 250));
        while (true) {
            if (JOptionPane.showConfirmDialog(this, form, "Add User", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            String u = user.getText().trim().toLowerCase();
            String error = null;
            if (!u.matches("[a-z0-9._-]{3,20}")) error = "Username: 3 to 20 letters, numbers, dot, dash or underscore.";
            else if (full.getText().trim().isEmpty()) error = "Enter the full name.";
            else if (pw.getPassword().length < Auth.MIN_PASSWORD) error = "The password needs at least " + Auth.MIN_PASSWORD + " characters.";
            else if (!java.util.Arrays.equals(pw.getPassword(), pw2.getPassword())) error = "The two passwords are not the same.";
            if (error != null) {
                JOptionPane.showMessageDialog(this, error);
                continue;
            }
            final char[] secret = pw.getPassword();
            final String fullName = full.getText().trim(), chosenRole = role[0];
            run("Could not add the user.", () -> db.addUser(u, fullName, chosenRole, secret, true), ok -> {
                if (!ok) JOptionPane.showMessageDialog(this, "The username \"" + u + "\" is already taken.");
                load();
            });
            return;
        }
    }

    private boolean lastAdminGuard(Document d, String why) {
        boolean isAdmin = "ADMIN".equals(d.getString("role")) && Boolean.TRUE.equals(d.get("active"));
        if (isAdmin && db.countActiveAdmins() <= 1) {
            JOptionPane.showMessageDialog(this, "There must always be at least one active Admin.\n(" + why + ")");
            return true;
        }
        return false;
    }

    private void changeRole() {
        Document d = selected();
        if (d == null) return;
        String username = d.getString("username");
        String[] role = new String[1];
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.add(new JLabel("New role for " + username + ":"), BorderLayout.NORTH);
        p.add(rolePicker(d.getString("role"), role), BorderLayout.CENTER);
        p.setPreferredSize(new Dimension(460, 80));
        if (JOptionPane.showConfirmDialog(this, p, "Change Role", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        if (role[0].equals(d.getString("role"))) return;
        if (!"ADMIN".equals(role[0]) && lastAdminGuard(d, "Cannot remove the last Admin role.")) return;
        run("Could not change the role.", () -> { db.setUserRole(username, role[0]); return true; }, ok -> load());
    }

    private void resetPassword() {
        Document d = selected();
        if (d == null) return;
        String username = d.getString("username");
        if (JOptionPane.showConfirmDialog(this, "Reset the password of " + username + "?\n"
                + "A temporary password will be created. They must choose a new password when they next sign in.",
                "Reset password", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
        final String temp = Auth.tempPassword();
        run("Could not reset the password.", () -> { db.setUserPassword(username, temp.toCharArray(), true); return true; },
                ok -> showTemporary(username, temp));
    }

    private void showTemporary(String username, String temp) {
        JTextField box = new JTextField(temp);
        box.setEditable(false);
        box.setFont(Ui.mono(18f));
        box.setHorizontalAlignment(SwingConstants.CENTER);
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(new JLabel("<html>Temporary password for <b>" + username + "</b> (shown only once):</html>"), BorderLayout.NORTH);
        p.add(box, BorderLayout.CENTER);
        p.add(new JLabel("Give it to the user. They must choose a new password when they sign in."), BorderLayout.SOUTH);
        JOptionPane.showMessageDialog(this, p, "Temporary password", JOptionPane.PLAIN_MESSAGE);
    }

    private void toggleActive() {
        Document d = selected();
        if (d == null) return;
        String username = d.getString("username");
        boolean active = Boolean.TRUE.equals(d.get("active"));
        if (active && username.equals(me.username)) {
            JOptionPane.showMessageDialog(this, "You cannot disable your own account while logged in.");
            return;
        }
        if (active && lastAdminGuard(d, "Cannot disable the last Admin.")) return;
        run("Could not update the account.", () -> { db.setUserActive(username, !active); return true; }, ok -> load());
    }
}
