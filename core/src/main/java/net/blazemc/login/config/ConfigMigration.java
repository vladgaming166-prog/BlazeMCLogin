package net.blazemc.login.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Adds newly introduced keys to existing YAML files without overwriting values.
 */
public final class ConfigMigration {

    private ConfigMigration() {
    }

    public static final String AUTH_PROMPT_BLOCK = """

            # =============================================================================
            # Authentication reminders (unauthenticated players only)
            # =============================================================================
            auth:
              reminders:
                chat-enabled: true
                interval-seconds: 5
                action-bar-enabled: true
              title:
                enabled: true
                fade-in-ticks: 10
                stay-ticks: 70
                fade-out-ticks: 10
                refresh-seconds: 4
            """;

    public static boolean migrateConfigYml(Path dataFolder) throws IOException {
        Path file = dataFolder.resolve("config.yml");
        if (!Files.exists(file)) {
            return false;
        }
        String yaml = Files.readString(file, StandardCharsets.UTF_8);
        boolean changed = false;
        if (!containsAuthSection(yaml)) {
            yaml = yaml.stripTrailing() + AUTH_PROMPT_BLOCK;
            changed = true;
        }
        if (!containsPremiumAutoLogin(yaml)) {
            boolean autoLogin = true;
            boolean authLobbyFirst = true;
            Path premiumFile = dataFolder.resolve("premium.yml");
            if (Files.exists(premiumFile)) {
                var premium = YamlSupport.load(premiumFile);
                autoLogin = YamlSupport.bool(premium, "premium.auto-login.enabled",
                        YamlSupport.bool(premium, "auto-login.enabled", true));
                authLobbyFirst = YamlSupport.bool(premium, "premium.auth-lobby-first",
                        YamlSupport.bool(premium, "auth-lobby-first", true));
            }
            yaml = yaml.stripTrailing() + """

                    # =============================================================================
                    # Premium auto-login (HMAC verification from the existing Velocity Bridge)
                    # Toggle live with /bml premiumusersautologin and /bml premiumauthlobby
                    # =============================================================================
                    premium:
                      auto-login: %s
                      auth-lobby-first: %s
                    """.formatted(autoLogin, authLobbyFirst);
            changed = true;
        }
        if (changed) {
            Files.writeString(file, yaml, StandardCharsets.UTF_8);
        }
        return changed;
    }

    static boolean containsAuthSection(String yaml) {
        if (yaml == null || yaml.isBlank()) {
            return false;
        }
        String[] lines = yaml.split("\\R");
        for (String line : lines) {
            String trimmed = line.strip();
            if (trimmed.startsWith("#") || trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.equals("auth:") || trimmed.startsWith("auth:")) {
                return true;
            }
        }
        return false;
    }

    static boolean containsPremiumAutoLogin(String yaml) {
        if (yaml == null || yaml.isBlank()) {
            return false;
        }
        String[] lines = yaml.split("\\R");
        boolean inPremium = false;
        for (String line : lines) {
            String trimmed = line.strip();
            if (trimmed.startsWith("#") || trimmed.isEmpty()) {
                continue;
            }
            if (!line.startsWith(" ") && !line.startsWith("\t") && trimmed.startsWith("premium:")) {
                inPremium = true;
                continue;
            }
            if (inPremium && !line.startsWith(" ") && !line.startsWith("\t") && trimmed.contains(":")) {
                inPremium = false;
            }
            if (inPremium && (trimmed.equals("auto-login:") || trimmed.startsWith("auto-login:"))) {
                return true;
            }
        }
        return false;
    }
}
