package com.mycompany.sugarbooinventoryv4;

import java.awt.*;
import java.util.Arrays;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * "Change password" window. forced = true is the first sign in after an Admin reset (or a new account):
 * no current password is asked, because the person just typed the temporary one.
 */
final class ChangePasswordDialog {

    private ChangePasswordDialog() { }

    /** @return true if the password was changed */
    static boolean show(Component parent, Db db, Auth.User user, boolean forced) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dlg = new JDialog(owner, forced ? "Choose a new password" : "Change password",
                Dialog.ModalityType.APPLICATION_MODAL);
        boolean[] changed = {false};

        Ui.RoundPassword cur = new Ui.RoundPassword(), n1 = new Ui.RoundPassword(), n2 = new Ui.RoundPassword();
        JLabel msg = new JLabel(" ");
        msg.setFont(Ui.font(Font.BOLD, 12f));
        msg.setForeground(Ui.RED);
        JCheckBox showPw = new JCheckBox("Show passwords");
        showPw.setOpaque(false);
        showPw.setFont(Ui.font(Font.PLAIN, 12f));
        char echo = cur.getEchoChar();
        showPw.addActionListener(e -> {
            for (JPasswordField f : new JPasswordField[]{cur, n1, n2}) f.setEchoChar(showPw.isSelected() ? (char) 0 : echo);
        });
        Ui.Btn save = Ui.Btn.primary(forced ? "Save and continue" : "Change password");
        Ui.Btn cancel = Ui.Btn.outline(forced ? "Back to sign in" : "Cancel", Ui.MUTED);
        cancel.addActionListener(e -> dlg.dispose());

        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBackground(Ui.BG);
        body.setBorder(new EmptyBorder(20, 26, 18, 26));
        body.add(left(title(forced ? "Choose your own password" : "Change your password")));
        body.add(Box.createVerticalStrut(2));
        body.add(left(note(forced ? "Your Admin gave you a temporary password. Pick a new one (at least "
                + Auth.MIN_PASSWORD + " characters)." : user.fullName + " (" + user.username + ")")));
        body.add(Box.createVerticalStrut(14));
        if (!forced) {
            body.add(left(label("Current password")));
            body.add(field(cur));
            body.add(Box.createVerticalStrut(10));
        }
        body.add(left(label("New password (at least " + Auth.MIN_PASSWORD + " characters)")));
        body.add(field(n1));
        body.add(Box.createVerticalStrut(10));
        body.add(left(label("Repeat new password")));
        body.add(field(n2));
        body.add(Box.createVerticalStrut(8));
        body.add(left(showPw));
        body.add(Box.createVerticalStrut(6));
        body.add(left(msg));
        body.add(Box.createVerticalStrut(8));
        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        row.setOpaque(false);
        row.add(cancel);
        row.add(save);
        body.add(left(row));

        save.addActionListener(e -> {
            char[] a = cur.getPassword(), b = n1.getPassword(), c = n2.getPassword();
            String problem = !forced && a.length == 0 ? "Enter your current password." : Auth.passwordProblem(b, c);
            if (problem == null && !forced && Arrays.equals(a, b)) problem = "The new password must be different from the current one.";
            if (problem != null) {
                msg.setText(problem);
                return;
            }
            save.setEnabled(false);
            msg.setForeground(Ui.MUTED);
            msg.setText("Saving...");
            new SwingWorker<Boolean, Void>() {
                @Override protected Boolean doInBackground() {
                    if (forced) {
                        db.setOwnPassword(user.username, b);
                        return true;
                    }
                    return db.changePassword(user.username, a, b);
                }

                @Override protected void done() {
                    msg.setForeground(Ui.RED);
                    try {
                        if (get()) {
                            changed[0] = true;
                            dlg.dispose();
                            if (!forced) JOptionPane.showMessageDialog(owner, "Your password was changed.");
                            return;
                        }
                        msg.setText("The current password is not correct.");
                    } catch (Exception ex) {
                        msg.setText("Could not reach the database. Try again.");
                    }
                    save.setEnabled(true);
                }
            }.execute();
        });

        dlg.setContentPane(body);
        dlg.getRootPane().setDefaultButton(save);
        dlg.setResizable(false);
        dlg.pack();
        dlg.setSize(Math.max(dlg.getWidth(), 420), dlg.getHeight());
        dlg.setLocationRelativeTo(owner);
        dlg.setVisible(true);
        return changed[0];
    }

    private static JLabel title(String t) {
        JLabel l = new JLabel(t);
        l.setFont(Ui.serif(20f));
        l.setForeground(Ui.TEXT);
        return l;
    }

    private static JLabel note(String t) {
        JLabel l = new JLabel("<html><div style='width:340px'>" + t.replace("<", "&lt;") + "</div></html>");
        l.setFont(Ui.font(Font.PLAIN, 12f));
        l.setForeground(Ui.MUTED);
        return l;
    }

    private static JLabel label(String t) {
        JLabel l = new JLabel(t);
        l.setFont(Ui.font(Font.BOLD, 12f));
        l.setForeground(Ui.TEXT);
        l.setBorder(new EmptyBorder(0, 4, 5, 0));
        return l;
    }

    private static JComponent field(JPasswordField f) {
        f.setPreferredSize(new Dimension(340, 40));
        f.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        return left(f);
    }

    private static <T extends JComponent> T left(T c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        return c;
    }
}
