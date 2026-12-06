package net.blazemc.login.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigMigrationTest {

    @TempDir
    Path temp;

    @Test
    void appendsAuthSectionWithoutChangingExistingLanguage() throws Exception {
        Files.writeString(temp.resolve("config.yml"), "language: en\ndebug: true\n", StandardCharsets.UTF_8);
        assertThat(ConfigMigration.migrateConfigYml(temp)).isTrue();
        String yaml = Files.readString(temp.resolve("config.yml"), StandardCharsets.UTF_8);
        assertThat(yaml).contains("language: en");
        assertThat(yaml).contains("debug: true");
        assertThat(yaml).contains("interval-seconds: 5");
        assertThat(ConfigMigration.migrateConfigYml(temp)).isFalse();
    }

    @Test
    void doesNotTreatCommentedAuthAsExistingSection() {
        assertThat(ConfigMigration.containsAuthSection("# auth:\nlanguage: ro\n")).isFalse();
        assertThat(ConfigMigration.containsAuthSection("language: ro\nauth:\n  reminders:\n    chat-enabled: true\n")).isTrue();
    }
}
