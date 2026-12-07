package net.blazemc.login.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Repairs known invalid YAML shapes, then parses every plugin YAML file with
 * SnakeYAML before CORE, DATABASE or AUTH initialize.
 */
public final class ConfigValidator {

    public static final List<String> DATA_FILES = List.of(
            "config.yml",
            "messages.yml",
            "security.yml",
            "database.yml",
            "premium.yml",
            "sessions.yml",
            "account-limits.yml",
            "login-spawn.yml",
            "login-restrictions.yml",
            "auth-lobby.yml"
    );

    private ConfigValidator() {
    }

    /**
     * Repair scalar-parent + nested-children YAML, then parse every present
     * configuration file. Does not delete files or rewrite valid documents.
     *
     * @return human-readable repair notes (empty when nothing changed)
     */
    public static List<String> repairAndValidate(Path dataFolder) throws IOException {
        List<String> notes = repair(dataFolder);
        validate(dataFolder);
        return notes;
    }

    public static List<String> repair(Path dataFolder) throws IOException {
        if (dataFolder == null || !Files.isDirectory(dataFolder)) {
            return List.of();
        }
        List<String> notes = new ArrayList<>();
        for (String name : DATA_FILES) {
            repairFile(dataFolder.resolve(name), name, notes);
        }
        Path langDir = dataFolder.resolve("lang");
        if (Files.isDirectory(langDir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(langDir, "*.yml")) {
                for (Path file : stream) {
                    repairFile(file, "lang/" + file.getFileName(), notes);
                }
            }
        }
        return List.copyOf(notes);
    }

    public static void validate(Path dataFolder) {
        if (dataFolder == null) {
            return;
        }
        for (String name : DATA_FILES) {
            Path file = dataFolder.resolve(name);
            if (Files.isRegularFile(file)) {
                YamlSupport.load(file);
            }
        }
        Path langDir = dataFolder.resolve("lang");
        if (Files.isDirectory(langDir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(langDir, "*.yml")) {
                for (Path file : stream) {
                    YamlSupport.load(file);
                }
            } catch (IOException ex) {
                throw new IllegalStateException("Unable to list lang YAML in " + langDir, ex);
            }
        }
    }

    private static void repairFile(Path file, String name, List<String> notes) throws IOException {
        if (!Files.isRegularFile(file)) {
            return;
        }
        String original = Files.readString(file, StandardCharsets.UTF_8);
        YamlRepair.Result repaired = YamlRepair.repair(original);
        if (!repaired.changed()) {
            return;
        }
        Files.writeString(file, repaired.yaml(), StandardCharsets.UTF_8);
        for (String note : repaired.notes()) {
            notes.add(name + ": " + note);
        }
    }
}
