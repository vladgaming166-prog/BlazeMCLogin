package net.blazemc.login.config;

import java.util.Locale;

public final class BooleanWords {

    private BooleanWords() {
    }

    public static Boolean parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "true", "on", "yes", "1" -> true;
            case "false", "off", "no", "0" -> false;
            default -> null;
        };
    }
}
