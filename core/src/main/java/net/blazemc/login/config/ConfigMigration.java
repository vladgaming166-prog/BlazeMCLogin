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
        if (containsAuthSection(yaml)) {
            return false;
        }
        String updated = yaml.stripTrailing() + AUTH_PROMPT_BLOCK;
        Files.writeString(file, updated, StandardCharsets.UTF_8);
        return true;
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
}
