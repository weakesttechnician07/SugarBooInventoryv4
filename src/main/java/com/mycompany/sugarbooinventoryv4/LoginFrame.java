package com.mycompany.sugarbooinventoryv4;

import java.util.function.Consumer;
import javax.swing.JFrame;

/** The sign-in window (the content is in LoginPanel). */
public class LoginFrame extends JFrame {

    public LoginFrame(Db db, Consumer<Auth.User> onSuccess) {
        super("Sugar Boo Inventory - Sign in");
        setContentPane(new LoginPanel(db, onSuccess));
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setResizable(false);
        pack();
        setLocationRelativeTo(null);
    }
}
