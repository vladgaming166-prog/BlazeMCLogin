package net.blazemc.login.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Updates a two-level YAML boolean without rewriting unrelated keys.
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
        Pattern keyPattern = Pattern.compile("(?m)^  " + Pattern.quote(key) + ":\\s*.*$");
        Matcher keyMatcher = keyPattern.matcher(body);
        if (keyMatcher.find()) {
            body = keyMatcher.replaceFirst(Matcher.quoteReplacement(line));
        } else {
            if (!body.startsWith("\n") && !body.isEmpty()) {
                body = "\n" + body;
            }
            if (!body.endsWith("\n")) {
                body = body + "\n";
            }
            body = "\n" + line + (body.startsWith("\n") ? body : "\n" + body);
        }
        return before + body + after;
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
