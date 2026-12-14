package com.mycompany.sugarbooinventoryv4;

import java.awt.*;
import java.util.Arrays;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import org.bson.Document;

/**
 * The sign-in window. Shows these states: ready, checking, wrong password, disabled account,
 * role without Inventory access, and a 30-second pause after 5 wrong attempts.
 */
public class LoginPanel extends JPanel {

    private static final int MAX_ATTEMPTS = 5, LOCK_SECONDS = 30;

    private final Db db;
    private final Consumer<Auth.User> onSuccess;
    private final Ui.RoundField username = new Ui.RoundField(16, false);
    private final Ui.RoundPassword password = new Ui.RoundPassword();
    private final JLabel message = new JLabel(" ", SwingConstants.CENTER);
    private final Ui.Btn signIn = Ui.Btn.primary("Sign in");
    private int failures;
    private javax.swing.Timer lockTimer;
    private int lockLeft;

    public LoginPanel(Db db, Consumer<Auth.User> onSuccess) {
        this.db = db;
        this.onSuccess = onSuccess;
        setBackground(Ui.BG);
        setLayout(new GridBagLayout());

        Ui.RoundPanel card = new Ui.RoundPanel(Ui.WHITE, Ui.BORDER, 26);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(30, 36, 26, 36));
        card.setPreferredSize(new Dimension(400, 500));

        Ui.Avatar logo = new Ui.Avatar("S", 56);
        JPanel logoRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        logoRow.setOpaque(false);
        logoRow.add(logo);
        logoRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        logoRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 58));
        card.add(logoRow);
        card.add(Box.createVerticalStrut(12));
        card.add(centered("Sugar Boo Inventory", Ui.serif(24f), Ui.TEXT));
        card.add(Box.createVerticalStrut(2));
//        card.add(centered("WOMENJIN \u2022 EST. 2026", Ui.font(Font.BOLD, 10f), Ui.PINK));
//        card.add(Box.createVerticalStrut(6));
        card.add(centered("Sign in to continue", Ui.font(Font.PLAIN, 13f), Ui.MUTED));
        card.add(Box.createVerticalStrut(22));

        card.add(label("Username"));
        username.setPlaceholder("e.g. admin");
        username.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        username.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(username);
        card.add(Box.createVerticalStrut(12));
        card.add(label("Password"));
        password.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        password.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(password);
        card.add(Box.createVerticalStrut(10));

        message.setFont(Ui.font(Font.BOLD, 12f));
        message.setForeground(Ui.RED);
        message.setAlignmentX(Component.LEFT_ALIGNMENT);
        message.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        card.add(message);
        card.add(Box.createVerticalStrut(8));

        signIn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        signIn.setPreferredSize(new Dimension(100, 44));
        signIn.setAlignmentX(Component.LEFT_ALIGNMENT);
        signIn.addActionListener(e -> attempt());
        card.add(signIn);
        card.add(Box.createVerticalGlue());
        card.add(centered("Forgot your password? Ask an Admin to reset it.", Ui.font(Font.PLAIN, 11f), Ui.MUTED));

        add(card);
        setPreferredSize(new Dimension(520, 620));
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (getRootPane() != null) getRootPane().setDefaultButton(signIn);      // Enter = Sign in
        SwingUtilities.invokeLater(username::requestFocusInWindow);
    }

    private static JLabel centered(String text, Font f, Color c) {
        JLabel l = new JLabel(text, SwingConstants.CENTER);
        l.setFont(f);
        l.setForeground(c);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setMaximumSize(new Dimension(Integer.MAX_VALUE, l.getPreferredSize().height + 4));
        return l;
    }

    private static JLabel label(String text) {
        JLabel l = new JLabel(text);
        l.setFont(Ui.font(Font.BOLD, 12f));
        l.setForeground(Ui.TEXT);
        l.setBorder(new EmptyBorder(0, 4, 5, 0));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private void attempt() {
        if (lockLeft > 0) return;
        final String name = username.getText().trim();
        final char[] pw = password.getPassword();
        if (name.isEmpty() || pw.length == 0) {
            show("Enter your username and password.", Ui.RED);
            return;
        }
        signIn.setEnabled(false);
        show("Checking...", Ui.MUTED);
        new SwingWorker<Auth.Outcome, Void>() {
            @Override protected Auth.Outcome doInBackground() {
                Document doc = db.findUser(name);
                Auth.Outcome o = Auth.login(doc, pw);
                if (o.result == Auth.Result.OK) db.touchLogin(o.user.username);
                return o;
            }

            @Override protected void done() {
                Arrays.fill(pw, '\0');
                signIn.setEnabled(true);
                try {
                    handle(get());
                } catch (Exception ex) {
                    show("Could not reach the database. Check your internet and try again.", Ui.RED);
                }
            }
        }.execute();
    }

    private void handle(Auth.Outcome o) {
        switch (o.result) {
            case OK:
                if (o.user.mustChangePassword && !ChangePasswordDialog.show(this, db, o.user, true)) {
                    show("Choose a new password to continue.", Ui.ORANGE);
                    password.setText("");
                    return;
                }
                db.setActor(o.user.username);
                if (lockTimer != null) lockTimer.stop();
                Window w = SwingUtilities.getWindowAncestor(this);
                if (w != null) w.dispose();
                onSuccess.accept(o.user);
                return;
            case DISABLED:
                show("This account is disabled. Ask an Admin.", Ui.RED);
                password.setText("");
                return;
            case NO_ACCESS:
                show("The " + o.user.role.label + " role cannot use the Inventory system.", Ui.ORANGE);
                password.setText("");
                return;
            default:
                failures++;
                password.setText("");
                if (failures >= MAX_ATTEMPTS) {
                    startLock();
                } else {
                    show("Wrong username or password. (" + (MAX_ATTEMPTS - failures) + " tries left)", Ui.RED);
                }
        }
    }

    private void startLock() {
        failures = 0;
        lockLeft = LOCK_SECONDS;
        signIn.setEnabled(false);
        show("Too many attempts. Try again in " + lockLeft + "s.", Ui.RED);
        lockTimer = new javax.swing.Timer(1000, e -> {
            lockLeft--;
            if (lockLeft <= 0) {
                lockTimer.stop();
                signIn.setEnabled(true);
                show(" ", Ui.RED);
            } else {
                show("Too many attempts. Try again in " + lockLeft + "s.", Ui.RED);
            }
        });
        lockTimer.start();
    }

    private void show(String text, Color c) {
        message.setText("<html><div style='text-align:center'>" + text + "</div></html>");
        message.setForeground(c);
    }
}
