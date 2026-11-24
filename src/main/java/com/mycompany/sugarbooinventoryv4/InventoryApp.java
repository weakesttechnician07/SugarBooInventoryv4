package com.mycompany.sugarbooinventoryv4;

import javax.swing.*;
import java.awt.EventQueue;

/**
 * Sugar Boo inventory management: entry point.
 * Connection string: set env var MONGODB_URI (or pass it as the first program argument),
 * otherwise the built-in DEFAULT_URI is used. After connecting, the login window appears.
 */
public class InventoryApp {

    static final String DATABASE_NAME = "sugarboo_inventory";
    /** Used when no MONGODB_URI / argument is given. Change this one line to switch clusters. */
    static final String DEFAULT_URI = "mongodb+srv://testUser:testPassword@testcluster.y6wthyg.mongodb.net/?appName=testCluster";

    private static Db db;

    public static void main(String[] args) {
        String uri = args.length > 0 ? args[0] : System.getenv("MONGODB_URI");
        if (uri == null || uri.isBlank()) {
            uri = DEFAULT_URI;
        }
        if (uri == null || uri.isBlank()) {
            System.exit(0);
        }
        final String connection = uri.trim();
        EventQueue.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // the default look is fine too
            }
            Ui.applyDialogDefaults();
            try {
                db = new Db(connection, DATABASE_NAME);
                db.seedIfEmpty();
                db.fillMissingDescriptions();
                db.seedUsersIfEmpty();
                showLogin();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(null,
                        "Could not connect to MongoDB Atlas:\n" + ex.getMessage()
                                + "\n\nCheck your connection string, password, and that your IP is allowed in Atlas Network Access.",
                        "Connection Error", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }

    /** The login window; after a successful login it opens the inventory, and logging out comes back here. */
    static void showLogin() {
        new LoginFrame(db, user -> new SugarBooInventory(db, user, InventoryApp::showLogin).setVisible(true))
                .setVisible(true);
    }
}
