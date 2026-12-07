package net.blazemc.login.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Updates a two-level YAML boolean without rewriting unrelated keys.
 * Nested mappings such as {@code auto-login: { enabled, success-message }}
 * are updated via {@code enabled} instead of collapsing the mapping into a
 * scalar (which leaves nested keys and produces invalid YAML).
 */
public final class YamlKeyPatcher {

    private YamlKeyPatcher() {
    }

    public static void upsertSectionBoolean(Path file, String section, String key, boolean value) throws IOException {
        String yaml = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
        Files.writeString(file, upsertSectionBoolean(yaml, section, key, value), StandardCharsets.UTF_8);
    }

    static String upsertSectionBoolean(String yaml, String section, String key, boolean value) {
        String source = yaml == null ? "" : yaml;
        String line = "  " + key + ": " + value;
        Pattern sectionPattern = Pattern.compile("(?m)^" + Pattern.quote(section) + ":\\s*$");
        Matcher sectionMatcher = sectionPattern.matcher(source);
        if (!sectionMatcher.find()) {
            String prefix = source.isBlank() ? "" : source.stripTrailing() + "\n\n";
            return prefix + section + ":\n" + line + "\n";
        }
        int sectionStart = sectionMatcher.end();
        int nextSection = nextTopLevelIndex(source, sectionStart);
        String before = source.substring(0, sectionStart);
        String body = source.substring(sectionStart, nextSection);
        String after = source.substring(nextSection);
        String updated = upsertKeyInSectionBody(body, key, value);
        YamlRepair.Result repaired = YamlRepair.repair(before + updated + after);
        return repaired.yaml();
    }

    private static String upsertKeyInSectionBody(String body, String key, boolean value) {
        String[] lines = body.split("\n", -1);
        List<String> out = new ArrayList<>(lines.length + 2);
        boolean found = false;
        int i = 0;
        while (i < lines.length) {
            String current = lines[i];
            if (!found && isTargetKey(current, key)) {
                found = true;
                boolean mapping = isBareMappingKey(current) || hasDeeperChildren(lines, i + 1, 2);
                if (mapping) {
                    out.add("  " + key + ":");
                    int j = i + 1;
                    List<String> children = new ArrayList<>();
                    while (j < lines.length && isNestedOrFiller(lines[j], 2)) {
                        children.add(lines[j]);
                        j++;
                    }
                    out.addAll(upsertEnabled(children, value));
                    i = j;
                    continue;
                }
                out.add("  " + key + ": " + value);
                i++;
                continue;
            }
            out.add(current);
            i++;
        }
        if (found) {
            return String.join("\n", out);
        }
        String insert = "\n  " + key + ": " + value;
        if (body.isEmpty()) {
            return insert + "\n";
        }
        if (!body.startsWith("\n")) {
            return insert + "\n" + body;
        }
        if (!body.endsWith("\n")) {
            return insert + body + "\n";
        }
        return insert + body;
    }

    private static boolean isTargetKey(String line, String key) {
        String leading = line.stripLeading();
        if (leading.startsWith("#") || leading.isEmpty()) {
            return false;
        }
        int indent = line.length() - leading.length();
        if (indent != 2) {
            return false;
        }
        return leading.equals(key + ":") || leading.startsWith(key + ":");
    }

    private static boolean isBareMappingKey(String line) {
        String leading = line.strip();
        return leading.matches("[A-Za-z0-9_.-]+:");
    }

    private static boolean hasDeeperChildren(String[] lines, int from, int parentIndent) {
        for (int i = from; i < lines.length; i++) {
            String line = lines[i];
            String leading = line.stripLeading();
            if (leading.isEmpty() || leading.startsWith("#")) {
                continue;
            }
            int indent = line.length() - leading.length();
            return indent > parentIndent;
        }
        return false;
    }

    private static boolean isNestedOrFiller(String line, int parentIndent) {
        String leading = line.stripLeading();
        if (leading.isEmpty() || leading.startsWith("#")) {
            return true;
        }
        int indent = line.length() - leading.length();
        return indent > parentIndent;
    }

    private static List<String> upsertEnabled(List<String> children, boolean value) {
        List<String> out = new ArrayList<>(children.size() + 1);
        boolean updated = false;
        for (String line : children) {
            String leading = line.stripLeading();
            if (!updated && (leading.equals("enabled:") || leading.startsWith("enabled:"))) {
                String indent = line.substring(0, line.length() - leading.length());
                out.add(indent + "enabled: " + value);
                updated = true;
            } else {
                out.add(line);
            }
        }
        if (!updated) {
            int insertAt = 0;
            while (insertAt < out.size()) {
                String leading = out.get(insertAt).stripLeading();
                if (leading.isEmpty() || leading.startsWith("#")) {
                    insertAt++;
                    continue;
                }
                break;
            }
            out.add(insertAt, childIndent(children) + "enabled: " + value);
        }
        return out;
    }

    private static String childIndent(List<String> children) {
        for (String line : children) {
            String leading = line.stripLeading();
            if (leading.isEmpty() || leading.startsWith("#")) {
                continue;
            }
            return line.substring(0, line.length() - leading.length());
        }
        return "    ";
    }

    private static int nextTopLevelIndex(String yaml, int from) {
        Pattern top = Pattern.compile("(?m)^[A-Za-z0-9_-]+:");
        Matcher matcher = top.matcher(yaml);
        if (matcher.find(from)) {
            return matcher.start();
        }
        return yaml.length();
    }
}
