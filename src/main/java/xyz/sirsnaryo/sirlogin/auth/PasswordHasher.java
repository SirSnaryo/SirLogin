package xyz.sirsnaryo.sirlogin.auth;

import org.mindrot.jbcrypt.BCrypt;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

public final class PasswordHasher {
    private static final int ITERATIONS = 210_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {
    }

    public static String hash(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        Base64.Encoder base64 = Base64.getEncoder();
        return ITERATIONS + ":" + base64.encodeToString(salt) + ":"
                + base64.encodeToString(derive(password, salt, ITERATIONS));
    }

    /** PBKDF2 (ours), bcrypt, and the salted SHA formats of AuthMe and nLogin. */
    public static boolean supported(String stored) {
        return stored.matches("\\d+:[^:]+:[^:]+") || stored.matches("\\$2[aby]\\$.{56}")
                || stored.matches("\\$SHA\\$[^$]+\\$[0-9a-f]{64}(\\$AUTHME)?")
                || stored.matches("\\$SHA(256|512)\\$[0-9a-f]+[$@][^$@]+");
    }

    public static boolean matches(String password, String stored) {
        if (!supported(stored)) return false;
        // jBCrypt only knows the 2a name of the same algorithm.
        if (stored.startsWith("$2")) return BCrypt.checkpw(password, "$2a" + stored.substring(3));
        if (stored.startsWith("$SHA$")) {
            String[] parts = stored.split("\\$");
            return same(digest("SHA-256", digest("SHA-256", password) + parts[2]), parts[3]);
        }
        if (stored.startsWith("$SHA")) {
            String[] parts = stored.split("[$@]");
            String type = parts[1].equals("SHA512") ? "SHA-512" : "SHA-256";
            return same(digest(type, digest(type, password) + parts[3]), parts[2]);
        }
        String[] parts = stored.split(":");
        byte[] salt = Base64.getDecoder().decode(parts[1]);
        byte[] expected = Base64.getDecoder().decode(parts[2]);
        return MessageDigest.isEqual(expected, derive(password, salt, Integer.parseInt(parts[0])));
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String digest(String type, String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(type)
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] derive(String password, byte[] salt, int iterations) {
        try {
            var spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
