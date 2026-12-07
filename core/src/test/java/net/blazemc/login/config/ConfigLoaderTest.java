package net.blazemc.login.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.blazemc.login.model.LanguageCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigLoaderTest {

    @TempDir
    Path temp;

    @Test
    void loadsSplitYamlFilesAndReloadChangesLanguage() throws Exception {
        Files.writeString(temp.resolve("config.yml"), "language: en\ndebug: true\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("security.yml"), """
                max-login-attempts: 7
                lock-duration-seconds: 10
                login-timeout-seconds: 20
                minimum-password-length: 10
                maximum-password-length: 32
                rate-limit:
                  enabled: false
                  attempts-per-minute: 3
                password-hashing:
                  algorithm: ARGON2ID
                  memory-kib: 8192
                  iterations: 2
                  parallelism: 1
                """, StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("premium.yml"), """
                premium:
                  auto-login:
                    enabled: false
                    success-message: false
                    require-verified-identity: true
                    bypass-password: false
                  bridge:
                    enabled: true
                    shared-secret: aabbcc
                """, StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("sessions.yml"), "sessions:\n  enabled: false\n  expiration-minutes: 5\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("account-limits.yml"), "account-limits:\n  enabled: true\n  max-accounts-per-ip: 0\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("login-restrictions.yml"), "login-restrictions:\n  allowed-commands:\n    - /login\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("database.yml"), "database:\n  type: SQLITE\n  sqlite:\n    file: custom.db\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("login-spawn.yml"), "login-spawn:\n  enabled: true\n  world: spawn\n  y: 64\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("auth-lobby.yml"), """
                auth-lobby:
                  enabled: true
                  world: auth
                  x: 8.5
                  y: 70
                  z: 8.5
                  yaw: 90
                  pitch: -5
                auth-world:
                  name: auth
                default-lobby:
                  world: hub
                  spawn:
                    enabled: true
                    world: hub
                    x: 100
                    y: 65
                    z: 100
                    yaw: 180
                    pitch: 0
                """, StandardCharsets.UTF_8);

        PluginSettings settings = new ConfigLoader().load(temp);
        assertThat(settings.language()).isEqualTo(LanguageCode.EN);
        assertThat(settings.security().maxLoginAttempts()).isEqualTo(7);
        assertThat(settings.security().minimumPasswordLength()).isEqualTo(10);
        assertThat(settings.premium().autoLoginEnabled()).isFalse();
        assertThat(settings.premium().authLobbyFirst()).isTrue();
        assertThat(settings.sessions().enabled()).isFalse();
        assertThat(settings.accountLimits().unlimited()).isTrue();
        assertThat(settings.database().sqliteFile()).isEqualTo("custom.db");
        assertThat(settings.loginSpawn().world()).isEqualTo("spawn");
        assertThat(settings.authLobby().authLobby().world()).isEqualTo("auth");
        assertThat(settings.authLobby().authWorld()).isEqualTo("auth");
        assertThat(settings.authLobby().defaultLobbyWorld()).isEqualTo("hub");
        assertThat(settings.authLobby().defaultLobbySpawn().x()).isEqualTo(100);
        assertThat(settings.prompts().chatEnabled()).isTrue();
        assertThat(settings.prompts().chatIntervalSeconds()).isEqualTo(5);
        assertThat(settings.prompts().titleEnabled()).isTrue();

        Files.writeString(temp.resolve("config.yml"), """
                language: en
                debug: true
                auth:
                  reminders:
                    chat-enabled: true
                    interval-seconds: 8
                    action-bar-enabled: false
                  title:
                    enabled: true
                    fade-in-ticks: 5
                    stay-ticks: 40
                    fade-out-ticks: 5
                    refresh-seconds: 6
                """, StandardCharsets.UTF_8);
        PluginSettings withPrompts = new ConfigLoader().load(temp);
        assertThat(withPrompts.prompts().chatIntervalSeconds()).isEqualTo(8);
        assertThat(withPrompts.prompts().actionBarEnabled()).isFalse();
        assertThat(withPrompts.prompts().titleStayTicks()).isEqualTo(40);

        Files.writeString(temp.resolve("config.yml"), "language: ro-ascii\n", StandardCharsets.UTF_8);
        PluginSettings reloaded = new ConfigLoader().load(temp);
        assertThat(reloaded.language()).isEqualTo(LanguageCode.RO_ASCII);

        Files.writeString(temp.resolve("config.yml"), """
                language: en
                premium:
                  auto-login: true
                  auth-lobby-first: false
                """, StandardCharsets.UTF_8);
        PluginSettings overlay = new ConfigLoader().load(temp);
        assertThat(overlay.premium().autoLoginEnabled()).isTrue();
        assertThat(overlay.premium().authLobbyFirst()).isFalse();

        Files.writeString(temp.resolve("config.yml"), """
                language: en
                premium:
                  auto-login: true
                    success-message: true
                    require-verified-identity: true
                    bypass-password: true
                  auth-lobby-first: false
                """, StandardCharsets.UTF_8);
        PluginSettings repaired = new ConfigLoader().load(temp);
        assertThat(repaired.premium().autoLoginEnabled()).isTrue();
        assertThat(repaired.premium().successMessage()).isTrue();
        assertThat(repaired.premium().requireVerifiedIdentity()).isTrue();
        assertThat(repaired.premium().bypassPassword()).isTrue();
        assertThat(repaired.premium().authLobbyFirst()).isFalse();
    }
}
