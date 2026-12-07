package net.blazemc.login.storage;

import java.sql.SQLException;

/**
 * Formats JDBC exception chains for logs without leaking passwords.
 */
public final class JdbcExceptionFormatter {

    private JdbcExceptionFormatter() {
    }

    public static String format(Throwable throwable) {
        if (throwable == null) {
            return "(no exception)";
        }
        StringBuilder builder = new StringBuilder();
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth < 24) {
            if (depth > 0) {
                builder.append("\nCaused by: ");
            }
            builder.append(current.getClass().getName()).append(": ").append(redact(current.getMessage()));
            if (current instanceof SQLException sql) {
                builder.append(" SQLState=").append(sql.getSQLState())
                        .append(" errorCode=").append(sql.getErrorCode());
                SQLException next = sql.getNextException();
                int nextDepth = 0;
                while (next != null && nextDepth < 8) {
                    builder.append("\nNext exception: ").append(next.getClass().getName())
                            .append(": ").append(redact(next.getMessage()))
                            .append(" SQLState=").append(next.getSQLState())
                            .append(" errorCode=").append(next.getErrorCode());
                    next = next.getNextException();
                    nextDepth++;
                }
            }
            current = current.getCause();
            depth++;
        }
        return builder.toString();
    }

    static String redact(String message) {
        if (message == null) {
            return "";
        }
        return message
                .replaceAll("(?i)(password=)([^&\\s;]+)", "$1***")
                .replaceAll("(?i)(pwd=)([^&\\s;]+)", "$1***")
                .replaceAll("(?i)(passwd=)([^&\\s;]+)", "$1***");
    }
}
