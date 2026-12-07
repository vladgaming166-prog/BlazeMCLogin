package net.blazemc.login.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class YamlKeyPatcherTest {

    @Test
    void appendsSectionWhenMissing() {
        String updated = YamlKeyPatcher.upsertSectionBoolean("language: en\n", "premium", "auto-login", true);
        assertThat(updated).contains("language: en");
        assertThat(updated).contains("premium:");
        assertThat(updated).contains("  auto-login: true");
    }

    @Test
    void replacesExistingKeyAndInsertsSibling() {
        String source = """
                language: en
                premium:
                  auto-login: true
                debug: false
                """;
        String replaced = YamlKeyPatcher.upsertSectionBoolean(source, "premium", "auto-login", false);
        assertThat(replaced).contains("  auto-login: false");
        assertThat(replaced).contains("debug: false");
        String inserted = YamlKeyPatcher.upsertSectionBoolean(replaced, "premium", "auth-lobby-first", true);
        assertThat(inserted).contains("  auto-login: false");
        assertThat(inserted).contains("  auth-lobby-first: true");
        assertThat(inserted).contains("language: en");
        assertThat(inserted).contains("debug: false");
    }

    @Test
    void parseBooleanWords() {
        assertThat(BooleanWords.parse("true")).isTrue();
        assertThat(BooleanWords.parse("FALSE")).isFalse();
        assertThat(BooleanWords.parse("yes")).isTrue();
        assertThat(BooleanWords.parse("off")).isFalse();
        assertThat(BooleanWords.parse("maybe")).isNull();
    }
}
