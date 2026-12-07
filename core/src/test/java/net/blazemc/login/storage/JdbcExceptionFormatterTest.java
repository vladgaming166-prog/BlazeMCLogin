package net.blazemc.login.storage;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcExceptionFormatterTest {

    @Test
    void formatsSqlExceptionChainAndRedactsPasswords() {
        SQLException next = new SQLException("next boom", "HY000", 1045);
        SQLException root = new SQLException("Access denied for user 'root' password=super-secret&other=1", "28000", 1045);
        root.setNextException(next);
        IllegalStateException wrapped = new IllegalStateException("database initialization failed", root);
        String formatted = JdbcExceptionFormatter.format(wrapped);
        assertThat(formatted).contains("IllegalStateException");
        assertThat(formatted).contains("SQLState=28000");
        assertThat(formatted).contains("errorCode=1045");
        assertThat(formatted).contains("Next exception");
        assertThat(formatted).contains("password=***");
        assertThat(formatted).doesNotContain("super-secret");
    }
}
