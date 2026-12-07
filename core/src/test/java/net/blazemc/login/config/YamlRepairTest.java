package net.blazemc.login.config;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class YamlRepairTest {

    @Test
    void successMessageIsBooleanNotMessageString() {
        Map<String, Object> premium = YamlSupport.loadString("""
                premium:
                  auto-login:
                    enabled: true
                    success-message: true
                    require-verified-identity: true
                    bypass-password: true
                """, "premium.yml");
        assertThat(YamlSupport.bool(premium, "premium.auto-login.success-message", false)).isTrue();
        assertThat(YamlSupport.value(premium, "premium.auto-login.success-message", null)).isInstanceOf(Boolean.class);
    }

    @Test
    void productionInvalidSnippetReportsLine32Column20() {
        String invalid = productionInvalidConfig();
        assertThat(invalid.split("\n")[31]).isEqualTo("    success-message: true");
        assertThatThrownBy(() -> YamlSupport.loadString(invalid, "config.yml"))
                .isInstanceOf(YamlSyntaxException.class)
                .satisfies(ex -> {
                    YamlSyntaxException yaml = (YamlSyntaxException) ex;
                    assertThat(yaml.fileName()).isEqualTo("config.yml");
                    assertThat(yaml.line()).isEqualTo(32);
                    assertThat(yaml.column()).isEqualTo(20);
                    assertThat(yaml.getMessage()).isEqualTo(
                            "Invalid YAML in config.yml at line 32, column 20: mapping values are not allowed here");
                    assertThat(yaml.getMessage()).doesNotContain("\n");
                });
    }

    @Test
    void repairsScalarAutoLoginWithNestedSuccessMessage() {
        YamlRepair.Result repaired = YamlRepair.repair("""
                premium:
                  auto-login: true
                    success-message: true
                    require-verified-identity: true
                    bypass-password: true
                  auth-lobby-first: true
                """);
        assertThat(repaired.changed()).isTrue();
        Map<String, Object> parsed = YamlSupport.loadString(repaired.yaml(), "config.yml");
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.enabled", false)).isTrue();
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.success-message", false)).isTrue();
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.require-verified-identity", false)).isTrue();
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.bypass-password", false)).isTrue();
        assertThat(YamlSupport.bool(parsed, "premium.auth-lobby-first", false)).isTrue();
    }

    @Test
    void doesNotRewriteValidNestedAutoLogin() {
        String valid = """
                premium:
                  auto-login:
                    enabled: true
                    success-message: true
                """;
        YamlRepair.Result repaired = YamlRepair.repair(valid);
        assertThat(repaired.changed()).isFalse();
        assertThat(repaired.yaml()).isEqualTo(valid);
    }

    @Test
    void doesNotRewriteBooleanAutoLoginWithoutNestedKeys() {
        String valid = """
                premium:
                  auto-login: true
                  auth-lobby-first: true
                """;
        YamlRepair.Result repaired = YamlRepair.repair(valid);
        assertThat(repaired.changed()).isFalse();
        assertThat(repaired.yaml()).isEqualTo(valid);
    }

    @Test
    void keepsExistingEnabledWhenRepairingSmashedMapping() {
        YamlRepair.Result repaired = YamlRepair.repair("""
                premium:
                  auto-login: false
                    enabled: false
                    success-message: true
                """);
        Map<String, Object> parsed = YamlSupport.loadString(repaired.yaml(), "premium.yml");
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.enabled", true)).isFalse();
        assertThat(YamlSupport.bool(parsed, "premium.auto-login.success-message", false)).isTrue();
    }

    static String productionInvalidConfig() {
        StringBuilder yaml = new StringBuilder();
        for (int i = 1; i <= 29; i++) {
            yaml.append("# pad ").append(i).append('\n');
        }
        yaml.append("premium:\n");
        yaml.append("  auto-login: true\n");
        yaml.append("    success-message: true\n");
        return yaml.toString();
    }
}
