package net.blazemc.login.config;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Repairs a specific invalid YAML shape: a scalar parent followed by nested
 * mapping keys. Production hit this as {@code auto-login: true} with
 * {@code success-message: true} still indented underneath.
 *
 * {@code success-message} is a boolean (show the lang string), not the message
 * text. The scalar is preserved as nested {@code enabled}.
 */
public final class YamlRepair {

    private static final Pattern SCALAR_KEY = Pattern.compile(
            "^([A-Za-z0-9_.-]+):\\s+([^#]+?)(?:\\s+#.*)?$");

    private YamlRepair() {
    }

    public record Result(String yaml, boolean changed, List<String> notes) {
    }

    public static Result repair(String yaml) {
        if (yaml == null || yaml.isEmpty()) {
            return new Result(yaml == null ? "" : yaml, false, List.of());
        }
        String[] lines = yaml.split("\n", -1);
        List<String> out = new ArrayList<>(lines.length + 4);
        List<String> notes = new ArrayList<>();
        boolean changed = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            Scalar parent = parseScalar(line);
            if (parent != null && hasNestedMappingChildren(lines, i + 1, parent.indent)) {
                out.add(parent.indentText + parent.key + ":");
                if (!nestedHasEnabled(lines, i + 1, parent.indent)) {
                    out.add(childIndent(lines, i + 1, parent.indent) + "enabled: " + parent.value);
                }
                notes.add("Converted '" + parent.key + ": " + parent.value
                        + "' with nested keys into a mapping (enabled=" + parent.value + ")");
                changed = true;
                continue;
            }
            out.add(line);
        }
        return new Result(String.join("\n", out), changed, List.copyOf(notes));
    }

    private static Scalar parseScalar(String line) {
        if (line == null) {
            return null;
        }
        String leading = line.stripLeading();
        if (leading.isEmpty() || leading.startsWith("#")) {
            return null;
        }
        Matcher matcher = SCALAR_KEY.matcher(leading);
        if (!matcher.matches()) {
            return null;
        }
        String value = matcher.group(2).trim();
        if (value.isEmpty() || value.startsWith("{") || value.startsWith("[")) {
            return null;
        }
        int indent = line.length() - leading.length();
        return new Scalar(indent, line.substring(0, indent), matcher.group(1), value);
    }

    static boolean hasNestedMappingChildren(String[] lines, int from, int parentIndent) {
        for (int i = from; i < lines.length; i++) {
            String line = lines[i];
            String leading = line.stripLeading();
            if (leading.isEmpty() || leading.startsWith("#")) {
                continue;
            }
            int indent = line.length() - leading.length();
            if (indent <= parentIndent) {
                return false;
            }
            return looksLikeKey(leading);
        }
        return false;
    }

    private static boolean nestedHasEnabled(String[] lines, int from, int parentIndent) {
        for (int i = from; i < lines.length; i++) {
            String line = lines[i];
            String leading = line.stripLeading();
            if (leading.isEmpty() || leading.startsWith("#")) {
                continue;
            }
            int indent = line.length() - leading.length();
            if (indent <= parentIndent) {
                return false;
            }
            if (leading.equals("enabled:") || leading.startsWith("enabled:")) {
                return true;
            }
        }
        return false;
    }

    private static String childIndent(String[] lines, int from, int parentIndent) {
        for (int i = from; i < lines.length; i++) {
            String line = lines[i];
            String leading = line.stripLeading();
            if (leading.isEmpty() || leading.startsWith("#")) {
                continue;
            }
            int indent = line.length() - leading.length();
            if (indent > parentIndent) {
                return line.substring(0, indent);
            }
            break;
        }
        return " ".repeat(parentIndent + 2);
    }

    static boolean looksLikeKey(String leading) {
        int colon = leading.indexOf(':');
        if (colon <= 0) {
            return false;
        }
        String name = leading.substring(0, colon);
        return name.matches("[A-Za-z0-9_.-]+");
    }

    private record Scalar(int indent, String indentText, String key, String value) {
    }
}
