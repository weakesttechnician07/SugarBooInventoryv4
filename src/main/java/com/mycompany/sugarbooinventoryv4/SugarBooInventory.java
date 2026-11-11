package com.mycompany.sugarbooinventoryv4;

import java.awt.GraphicsEnvironment;
import java.awt.Dimension;
import java.awt.Rectangle;
import javax.swing.JFrame;

/** The Inventory window (the content is in InventoryPanel). */
public class SugarBooInventory extends JFrame {

    private final InventoryPanel panel;

    public SugarBooInventory(Db db, Auth.User user, Runnable onLogout) {
        super("Sugar Boo Inventory - " + user.fullName + " (" + user.role.label + ")");
        panel = new InventoryPanel(db, user, onLogout);
        setContentPane(panel);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1440, screen.width - 40), Math.min(900, screen.height - 40));
        setMinimumSize(new Dimension(Math.min(1100, screen.width), Math.min(640, screen.height)));
        setLocationRelativeTo(null);
    }

    @Override
    public void dispose() {
        panel.stop();
        super.dispose();
    }
}
