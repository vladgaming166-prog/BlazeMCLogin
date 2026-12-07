package net.blazemc.login.config;

import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.error.Mark;

/**
 * Configuration YAML could not be parsed. Message is a single line so CORE
 * diagnostics keep the filename, line and column.
 */
public final class YamlSyntaxException extends IllegalStateException {

    private final String fileName;
    private final int line;
    private final int column;

    public YamlSyntaxException(String fileName, int line, int column, String message, Throwable cause) {
        super(message, cause);
        this.fileName = fileName;
        this.line = line;
        this.column = column;
    }

    public static YamlSyntaxException from(String fileName, YAMLException ex) {
        Mark mark = null;
        if (ex instanceof MarkedYAMLException marked) {
            mark = marked.getProblemMark();
        }
        int line = mark == null ? -1 : mark.getLine() + 1;
        int column = mark == null ? -1 : mark.getColumn() + 1;
        String problem = problemText(ex);
        String name = (fileName == null || fileName.isBlank()) ? "unknown.yml" : fileName;
        String message;
        if (line > 0 && column > 0) {
            message = "Invalid YAML in " + name + " at line " + line + ", column " + column + ": " + problem;
        } else if (line > 0) {
            message = "Invalid YAML in " + name + " at line " + line + ": " + problem;
        } else {
            message = "Invalid YAML in " + name + ": " + problem;
        }
        return new YamlSyntaxException(name, line, column, message, ex);
    }

    public String fileName() {
        return fileName;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }

    private static String problemText(YAMLException ex) {
        if (ex instanceof MarkedYAMLException marked && marked.getProblem() != null) {
            return oneLine(marked.getProblem());
        }
        if (ex.getMessage() == null) {
            return ex.getClass().getSimpleName();
        }
        return oneLine(ex.getMessage());
    }

    static String oneLine(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        int newline = text.indexOf('\n');
        String first = newline < 0 ? text : text.substring(0, newline);
        return first.replace('\r', ' ').trim();
    }
}
