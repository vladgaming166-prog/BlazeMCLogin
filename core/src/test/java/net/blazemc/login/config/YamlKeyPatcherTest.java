package net.blazemc.login.config;

import java.util.Map;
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
    void nestedAutoLoginMappingUpdatesEnabledWithoutSmashingChildren() {
        String source = """
                premium:
                  auto-login:
                    enabled: true
                    success-message: true
                    require-verified-identity: true
                    bypass-password: true
                """;
        String updated = YamlKeyPatcher.upsertSectionBoolean(source, "premium", "auto-login", false);
        assertThat(updated).contains("  auto-login:");
        assertThat(updated).doesNotContain("  auto-login: false");
        assertThat(updated).contains("    enabled: false");
        assertThat(updated).contains("    success-message: true");
        assertThat(updated).contains("    require-verified-identity: true");
        Map<String, Object> parsed = YamlSupport.loadString(updated, "premium.yml");
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.enabled", true)).isFalse();
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.success-message", false)).isTrue();
    }

    @Test
    void smashedScalarWithNestedKeysIsRepairedWhenPatching() {
        String smashed = """
                premium:
                  auto-login: true
                    success-message: true
                    bypass-password: true
                """;
        String updated = YamlKeyPatcher.upsertSectionBoolean(smashed, "premium", "auto-login", true);
        Map<String, Object> parsed = YamlSupport.loadString(updated, "config.yml");
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.enabled", false)).isTrue();
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.success-message", false)).isTrue();
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.bypass-password", false)).isTrue();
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
