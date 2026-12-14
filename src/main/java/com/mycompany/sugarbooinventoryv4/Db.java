package com.mycompany.sugarbooinventoryv4;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.Updates;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.Binary;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * All MongoDB Atlas access for the inventory system.
 * Shares the "products" and "stock_movements" collections with the Sugar Boo POS.
 */
public class Db implements AutoCloseable {

    private final MongoClient client;
    private final MongoCollection<Document> products;
    private final MongoCollection<Document> movements;
    private final MongoCollection<Document> users;
    private volatile String actor = "";       // who is logged in, written on every stock movement

    public Db(String uri, String dbName) {
        MongoClientSettings settings = MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString(uri))
                .applyToClusterSettings(b -> b.serverSelectionTimeout(5, TimeUnit.SECONDS))
                .build();
        client = MongoClients.create(settings);
        MongoDatabase db = client.getDatabase(dbName);
        products = db.getCollection("products");
        movements = db.getCollection("stock_movements");
        users = db.getCollection("users");
        users.createIndex(Indexes.ascending("username"), new IndexOptions().unique(true));
        products.createIndex(Indexes.ascending("sku"), new IndexOptions().unique(true));
        movements.createIndex(Indexes.compoundIndex(
                Indexes.ascending("sku"), Indexes.descending("timestamp")));
    }

    /** Every product, sorted by name. Searching and filtering is done in the window. */
    public List<Document> findProducts() {
        return products.find().sort(Sorts.ascending("name")).into(new ArrayList<>());
    }

    public long countProducts() {
        return products.countDocuments();
    }

    /** Returns false if the SKU already exists. photo may be null. */
    public boolean addProduct(String sku, String name, String description, String category,
                              double price, int qty, int reorderLevel, byte[] photo) {
        return addProduct(sku, name, description, category, price, qty, reorderLevel, photo, null);
    }

    /**
     * sizes = optional list of {label, price} (2 or more). When given, "price" should be the smallest size price,
     * so totals and CSV keep working. Stock stays ONE number for the whole product.
     */
    public boolean addProduct(String sku, String name, String description, String category,
                              double price, int qty, int reorderLevel, byte[] photo, List<Document> sizes) {
        Date now = new Date();
        Document d = new Document("sku", sku)
                .append("name", name)
                .append("description", description == null ? "" : description)
                .append("category", category)
                .append("price", price)
                .append("quantity", qty)
                .append("reorderLevel", reorderLevel)
                .append("createdAt", now)
                .append("updatedAt", now);
        if (sizes != null && sizes.size() > 1) {
            d.append("sizes", sizes);
        }
        if (photo != null && photo.length > 0) {
            d.append("photo", new Binary(photo));
        }
        try {
            products.insertOne(d);
        } catch (MongoWriteException ex) {
            if (ex.getError().getCode() == 11000) {      // duplicate SKU (unique index)
                return false;
            }
            throw ex;
        }
        if (qty > 0) logMovement(sku, "IN", qty, "Initial stock");
        return true;
    }

    /** Quantity is NOT changed here (use adjustStock). newPhoto null = keep the current photo. */
    public void updateProduct(String sku, String name, String description, String category,
                              double price, int reorderLevel, byte[] newPhoto) {
        updateProduct(sku, name, description, category, price, reorderLevel, newPhoto, null);
    }

    /** sizes: null = leave the sizes as they are; fewer than 2 = remove the sizes; otherwise replace them. */
    public void updateProduct(String sku, String name, String description, String category,
                              double price, int reorderLevel, byte[] newPhoto, List<Document> sizes) {
        List<Bson> changes = new ArrayList<>();
        changes.add(Updates.set("name", name));
        changes.add(Updates.set("description", description == null ? "" : description));
        changes.add(Updates.set("category", category));
        changes.add(Updates.set("price", price));
        changes.add(Updates.set("reorderLevel", reorderLevel));
        changes.add(Updates.set("updatedAt", new Date()));
        if (sizes != null) {
            changes.add(sizes.size() > 1 ? Updates.set("sizes", sizes) : Updates.unset("sizes"));
        }
        if (newPhoto != null && newPhoto.length > 0) {
            changes.add(Updates.set("photo", new Binary(newPhoto)));
        }
        products.updateOne(Filters.eq("sku", sku), Updates.combine(changes));
    }

    public void deleteProduct(String sku) {
        products.deleteOne(Filters.eq("sku", sku));
    }

    /**
     * Atomically changes stock. For negative deltas the update only matches
     * if enough stock exists, so quantity can never go below zero.
     */
    public boolean adjustStock(String sku, int delta, String type, String note) {
        Bson filter = delta < 0
                ? Filters.and(Filters.eq("sku", sku), Filters.gte("quantity", -delta))
                : Filters.eq("sku", sku);
        long modified = products.updateOne(filter, Updates.combine(
                Updates.inc("quantity", delta),
                Updates.set("updatedAt", new Date()))).getModifiedCount();
        if (modified == 1) {
            logMovement(sku, type, Math.abs(delta), note);
            return true;
        }
        return false;
    }

    /** Newest first. Includes IN, OUT and the POS's SALE movements. */
    public List<Document> history(String sku) {
        return movements.find(Filters.eq("sku", sku))
                .sort(Sorts.descending("timestamp")).limit(200).into(new ArrayList<>());
    }

    private void logMovement(String sku, String type, int qty, String note) {
        movements.insertOne(new Document("sku", sku)
                .append("type", type)
                .append("quantity", qty)
                .append("note", note == null ? "" : note)
                .append("by", actor)
                .append("timestamp", new Date()));
    }


    // ---- users and roles (shared by the Inventory and, later, the POS) ----

    /** Name written as "by" on stock movements. Set after login, cleared on logout. */
    public void setActor(String username) {
        actor = username == null ? "" : username;
    }

    public Document findUser(String username) {
        return users.find(Filters.eq("username", username.trim().toLowerCase())).first();
    }

    public List<Document> listUsers() {
        return users.find().sort(Sorts.ascending("username")).into(new ArrayList<>());
    }

    /** Returns false if the username is taken. Only the salt and hash of the password are stored. */
    public boolean addUser(String username, String fullName, String role, char[] password) {
        return addUser(username, fullName, role, password, false);
    }

    /** mustChange = true: the new user has to choose their own password at the first sign in. */
    public boolean addUser(String username, String fullName, String role, char[] password, boolean mustChange) {
        String[] h = Auth.newHash(password);
        Document d = new Document("username", username.trim().toLowerCase())
                .append("fullName", fullName)
                .append("role", role)
                .append("active", true)
                .append("salt", h[0])
                .append("hash", h[1])
                .append("iterations", Auth.ITERATIONS)
                .append("mustChangePassword", mustChange)
                .append("createdAt", new Date())
                .append("lastLoginAt", null);
        try {
            users.insertOne(d);
            return true;
        } catch (MongoWriteException ex) {
            if (ex.getError().getCode() == 11000) return false;
            throw ex;
        }
    }

    public void setUserRole(String username, String role) {
        users.updateOne(Filters.eq("username", username), Updates.set("role", role));
    }

    public void setUserActive(String username, boolean active) {
        users.updateOne(Filters.eq("username", username), Updates.set("active", active));
    }

    public void setUserPassword(String username, char[] password) {
        setUserPassword(username, password, false);
    }

    /** mustChange = true for an Admin reset: the user must pick a new password at the next sign in. */
    public void setUserPassword(String username, char[] password, boolean mustChange) {
        String[] h = Auth.newHash(password);
        users.updateOne(Filters.eq("username", username), Updates.combine(
                Updates.set("salt", h[0]), Updates.set("hash", h[1]),
                Updates.set("iterations", Auth.ITERATIONS),
                Updates.set("mustChangePassword", mustChange)));
    }

    /** Own password change: checks the current password first. false = the current password was wrong. */
    public boolean changePassword(String username, char[] current, char[] fresh) {
        Document d = findUser(username);
        if (d == null) return false;
        Number it = d.get("iterations", Number.class);
        if (!Auth.matches(current, String.valueOf(d.get("salt")), String.valueOf(d.get("hash")),
                it == null ? Auth.ITERATIONS : it.intValue())) return false;
        setUserPassword(username, fresh, false);
        return true;
    }

    /** After the forced change at sign in (the person just typed the temporary password). */
    public void setOwnPassword(String username, char[] fresh) {
        setUserPassword(username, fresh, false);
    }

    public void touchLogin(String username) {
        users.updateOne(Filters.eq("username", username), Updates.set("lastLoginAt", new Date()));
    }

    public long countActiveAdmins() {
        return users.countDocuments(Filters.and(Filters.eq("role", "ADMIN"), Filters.eq("active", true)));
    }

    /** First run only: three demo accounts so every role can be shown. Change these passwords afterwards! */
    public void seedUsersIfEmpty() {
        if (users.countDocuments() > 0) return;
        addUser("admin", "Shop Owner", "ADMIN", "admin123".toCharArray());
        addUser("staff", "Inventory Staff", "STAFF", "staff123".toCharArray());
        addUser("cashier", "Cashier", "CASHIER", "cashier123".toCharArray());
    }

    // ---- first-run data ----

    private static final Object[][] SEED = {
        // sku, name, description, category, price, quantity
        {"FT-001", "Fruit Tart", "Fresh glazed seasonal berries", "Pastry", 120.0, 20},
        {"SC-002", "Strawberry Crepe", "Chantilly vanilla cream filling", "Pastry", 150.0, 20},
        {"BP-003", "Banana Parfait", "Sweet atelier dessert", "Dessert", 130.0, 15},
        {"CN-004", "Canele", "Bordeaux caramelized crust", "Pastry", 65.0, 30},
        {"EC-005", "Eclair", "Choux with chocolate ganache", "Pastry", 90.0, 25},
        {"MD-006", "Madeleine", "French shell sponge cake", "Pastry", 50.0, 40},
        {"SM-007", "Strawberry Milk", "Fresh puree & organic milk", "Drink", 130.0, 20},
        {"CC-008", "Cotton Candy Cappuccino", "Signature pink foam latte", "Drink", 125.0, 20},
        {"PV-009", "Pink Velvet Hot Choco", "White chocolate & ruby cacao", "Drink", 120.0, 20},
    };

    /** Adds the 9 menu items if the collection is empty. */
    public void seedIfEmpty() {
        if (countProducts() > 0) return;
        for (Object[] s : SEED) {
            addProduct((String) s[0], (String) s[1], (String) s[2], (String) s[3],
                    (Double) s[4], (Integer) s[5], 5, null);
        }
    }

    /** Products created before the description field existed get the default description. */
    public void fillMissingDescriptions() {
        for (Object[] s : SEED) {
            products.updateOne(
                    Filters.and(Filters.eq("sku", s[0]), Filters.exists("description", false)),
                    Updates.set("description", s[2]));
        }
    }

    @Override
    public void close() {
        client.close();
    }
}
