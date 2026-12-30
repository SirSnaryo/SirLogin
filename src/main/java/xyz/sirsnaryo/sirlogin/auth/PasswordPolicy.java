package xyz.sirsnaryo.sirlogin.auth;

import xyz.sirsnaryo.sirlogin.config.Settings;

import java.util.List;
import java.util.Locale;

final class PasswordPolicy {
    private PasswordPolicy() {
    }

    static String problem(String password, String name, Settings settings) {
        int length = password.codePointCount(0, password.length());
        if (length < settings.minPassword() || length > settings.maxPassword()) return "password-length";
        if (password.codePoints().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c)
                || Character.isISOControl(c) || c == 0xA7)) {
            return "password-characters";
        }
        String lower = password.toLowerCase(Locale.ROOT);
        String reversed = new StringBuilder(lower).reverse().toString();
        List<String> blocked = settings.config().getStringList("password.blocked");
        boolean listed = blocked.stream().anyMatch(b -> b.equalsIgnoreCase(lower) || b.equalsIgnoreCase(reversed));
        if (listed || lower.equalsIgnoreCase(name) || reversed.equalsIgnoreCase(name)
                || lower.chars().distinct().count() == 1 || sequence(lower, 1) || sequence(lower, -1)) {
            return "password-weak";
        }
        boolean letter = password.codePoints().anyMatch(Character::isLetter);
        boolean number = password.codePoints().anyMatch(Character::isDigit);
        boolean symbol = password.codePoints().anyMatch(c -> !Character.isLetterOrDigit(c));
        if (settings.config().getBoolean("password.require-letter") && !letter
                || settings.config().getBoolean("password.require-number") && !number
                || settings.config().getBoolean("password.require-symbol") && !symbol) {
            return "password-require";
        }
        return null;
    }

    private static boolean sequence(String text, int step) {
        for (int i = 1; i < text.length(); i++) {
            char a = text.charAt(i - 1);
            char b = text.charAt(i);
            boolean digits = a >= '0' && a <= '9' && b >= '0' && b <= '9';
            if (digits ? Math.floorMod(b - a - step, 10) != 0 : b - a != step) return false;
        }
        return true;
    }
}
