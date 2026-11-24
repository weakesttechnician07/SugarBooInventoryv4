package com.mycompany.sugarbooinventoryv4;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.bson.Document;

/**
 * Login and roles (RBAC). Passwords are never stored: only a random salt and a PBKDF2 hash.
 * WHAT EACH ROLE MAY DO is decided in the Role enum below, in one place.
 */
public final class Auth {

    private Auth() { }

    /** The roles. Change the true/false answers here to change what a role is allowed to do. */
    public enum Role {
        ADMIN("Admin"),
        STAFF("Inventory Staff"),
        CASHIER("Cashier");

        public final String label;

        Role(String label) {
            this.label = label;
        }

        public boolean canUseInventory()   { return this != CASHIER; }   // the Cashier is for the POS only
        public boolean canChangePrice()    { return this == ADMIN; }
        public boolean canDeleteProducts() { return this == ADMIN; }
        public boolean canManageUsers()    { return this == ADMIN; }

        /** Unknown text becomes the lowest role, never a higher one. */
        public static Role of(String s) {
            for (Role r : values()) if (r.name().equalsIgnoreCase(s)) return r;
            return CASHIER;
        }
    }

    /** The person who is logged in. */
    public static final class User {
        public final String username, fullName;
        public final Role role;
        /** true after an Admin reset or for a new account: the user must choose their own password first. */
        public final boolean mustChangePassword;

        public User(String username, String fullName, Role role) {
            this(username, fullName, role, false);
        }

        public User(String username, String fullName, Role role, boolean mustChangePassword) {
            this.username = username;
            this.fullName = fullName == null || fullName.isEmpty() ? username : fullName;
            this.role = role;
            this.mustChangePassword = mustChangePassword;
        }
    }

    public enum Result { OK, BAD_LOGIN, DISABLED, NO_ACCESS }

    public static final class Outcome {
        public final Result result;
        public final User user;

        Outcome(Result result, User user) {
            this.result = result;
            this.user = user;
        }
    }

    // ---- passwords ----
    static final int ITERATIONS = 120_000;
    /** Shortest password allowed (same rule in both apps). */
    public static final int MIN_PASSWORD = 8;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String TEMP_CHARS = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";   // no 0/O/1/l/I

    /** A readable one-time password like Boo-7k3p-Qx9m. */
    static String tempPassword() {
        StringBuilder sb = new StringBuilder("Boo-");
        for (int i = 0; i < 8; i++) {
            if (i == 4) sb.append('-');
            sb.append(TEMP_CHARS.charAt(RANDOM.nextInt(TEMP_CHARS.length())));
        }
        return sb.toString();
    }

    /** null = the new password is fine, otherwise the message to show. */
    static String passwordProblem(char[] pw, char[] again) {
        if (pw.length < MIN_PASSWORD) return "The password needs at least " + MIN_PASSWORD + " characters.";
        if (!java.util.Arrays.equals(pw, again)) return "The two passwords are not the same.";
        return null;
    }

    /** @return {salt, hash} as Base64 text */
    static String[] newHash(char[] password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return new String[]{Base64.getEncoder().encodeToString(salt),
                Base64.getEncoder().encodeToString(pbkdf2(password, salt, ITERATIONS))};
    }

    static boolean matches(char[] password, String saltB64, String hashB64, int iterations) {
        try {
            byte[] expected = Base64.getDecoder().decode(hashB64);
            byte[] actual = pbkdf2(password, Base64.getDecoder().decode(saltB64), iterations);
            return MessageDigest.isEqual(expected, actual);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static byte[] pbkdf2(char[] password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception ex) {
            throw new IllegalStateException("Password hashing is not available", ex);
        } finally {
            spec.clearPassword();
        }
    }

    /** Checks a typed password against the stored user document (null = no such user). */
    static Outcome login(Document doc, char[] password) {
        if (doc == null) {
            newHash(password);                      // same work as a real check, so timing doesn't reveal usernames
            return new Outcome(Result.BAD_LOGIN, null);
        }
        Number it = doc.get("iterations", Number.class);
        boolean ok = matches(password, String.valueOf(doc.get("salt")), String.valueOf(doc.get("hash")),
                it == null ? ITERATIONS : it.intValue());
        if (!ok) return new Outcome(Result.BAD_LOGIN, null);
        if (!Boolean.TRUE.equals(doc.get("active"))) return new Outcome(Result.DISABLED, null);
        User u = new User(doc.getString("username"), doc.getString("fullName"), Role.of(doc.getString("role")),
                Boolean.TRUE.equals(doc.get("mustChangePassword")));
        if (!u.role.canUseInventory()) return new Outcome(Result.NO_ACCESS, u);
        return new Outcome(Result.OK, u);
    }
}
