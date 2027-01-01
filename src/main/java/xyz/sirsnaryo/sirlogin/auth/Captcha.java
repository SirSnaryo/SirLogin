package xyz.sirsnaryo.sirlogin.auth;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A short code a new player copies before registering. Stops simple bots. */
final class Captcha {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final SecureRandom random = new SecureRandom();
    private final Map<String, String> codes = new ConcurrentHashMap<>();

    String code(String name) {
        if (codes.size() > 10_000) codes.clear();
        return codes.computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> {
            StringBuilder code = new StringBuilder();
            for (int i = 0; i < 5; i++) code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            return code.toString();
        });
    }

    boolean solve(String name, String typed) {
        if (!code(name).equalsIgnoreCase(typed.trim())) return false;
        codes.remove(name.toLowerCase(Locale.ROOT));
        return true;
    }
}
