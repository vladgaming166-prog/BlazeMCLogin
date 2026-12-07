package net.blazemc.login.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;
import java.util.stream.Stream;
import net.blazemc.login.auth.AuthService;
import net.blazemc.login.auth.PluginReadiness;
import net.blazemc.login.ip.AccountLimitService;
import net.blazemc.login.ip.IpHasher;
import net.blazemc.login.security.Argon2PasswordHasher;
import net.blazemc.login.security.PasswordPolicy;
import net.blazemc.login.security.SecureTokens;
import net.blazemc.login.session.SessionService;
import net.blazemc.login.storage.AccountRepository;
import net.blazemc.login.storage.DatabaseManager;
import net.blazemc.login.storage.PremiumReservationRepository;
import net.blazemc.login.storage.SessionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigValidatorTest {

    @TempDir
    Path temp;

    @Test
    void bundledPluginYamlParsesWithSnakeYaml() throws Exception {
        Path resources = findResources();
        assertThat(resources).isNotNull();
        try (Stream<Path> files = Files.walk(resources)) {
            List<Path> yamlFiles = files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".yml"))
                    .toList();
            assertThat(yamlFiles).isNotEmpty();
            for (Path file : yamlFiles) {
                String relative = resources.relativize(file).toString().replace('\\', '/');
                YamlSupport.loadString(Files.readString(file, StandardCharsets.UTF_8), relative);
            }
        }
    }

    @Test
    void repairsProductionConfigThenCoreDatabaseAuthInitialize() throws Exception {
        Files.writeString(temp.resolve("config.yml"), YamlRepairTest.productionInvalidConfig(), StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("premium.yml"), """
                premium:
                  auto-login:
                    enabled: true
                    success-message: true
                    require-verified-identity: true
                    bypass-password: true
                  bridge:
                    enabled: true
                    channel: blazemclogin:v1
                    max-message-age-seconds: 15
                    wait-for-bridge-millis: 1500
                    shared-secret: ""
                """, StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("security.yml"), """
                max-login-attempts: 5
                lock-duration-seconds: 300
                login-timeout-seconds: 60
                minimum-password-length: 8
                maximum-password-length: 64
                secrets:
                  ip-hmac: 00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff
                  session-hmac: ff00112233445566778899aabbccddeeff00112233445566778899aabbccddee
                """, StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("database.yml"), "database:\n  type: SQLITE\n  sqlite:\n    file: accounts.db\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("sessions.yml"), "sessions:\n  enabled: true\n  expiration-minutes: 30\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("account-limits.yml"), "account-limits:\n  enabled: true\n  max-accounts-per-ip: 3\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("login-restrictions.yml"), "login-restrictions:\n  allowed-commands:\n    - /login\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("login-spawn.yml"), "login-spawn:\n  enabled: false\n", StandardCharsets.UTF_8);
        Files.writeString(temp.resolve("auth-lobby.yml"), "auth-lobby:\n  enabled: false\n", StandardCharsets.UTF_8);

        List<String> notes = ConfigValidator.repairAndValidate(temp);
        assertThat(notes).isNotEmpty();
        assertThat(Files.readString(temp.resolve("config.yml"), StandardCharsets.UTF_8))
                .contains("  auto-login:")
                .contains("    enabled: true")
                .contains("    success-message: true")
                .doesNotContain("  auto-login: true\n    success-message");

        PluginReadiness readiness = new PluginReadiness();
        PluginSettings settings = new ConfigLoader().load(temp);
        readiness.markReady(PluginReadiness.Component.CORE);
        assertThat(settings.premium().autoLoginEnabled()).isTrue();
        assertThat(settings.premium().successMessage()).isTrue();
        assertThat(settings.premium().requireVerifiedIdentity()).isTrue();
        assertThat(settings.premium().bypassPassword()).isTrue();

        DatabaseManager database = new DatabaseManager(settings.database(), temp, Logger.getLogger("yaml-core"));
        database.open();
        try {
            readiness.markReady(PluginReadiness.Component.DATABASE);
            assertThat(database.isOpen()).isTrue();
            AccountRepository accounts = new AccountRepository(database);
            IpHasher ipHasher = new IpHasher(SecureTokens.randomBytes(32));
            AuthService auth = new AuthService(
                    accounts,
                    new Argon2PasswordHasher(8192, 1, 1),
                    new PasswordPolicy(settings.security()),
                    new AccountLimitService(accounts, ipHasher),
                    new SessionService(new SessionRepository(database), SecureTokens.randomBytes(32)),
                    settings,
                    new PremiumReservationRepository(database)
            );
            readiness.markReady(PluginReadiness.Component.AUTH);
            readiness.markUnavailable(PluginReadiness.Component.PREMIUM_BRIDGE, "no live proxy in unit test");
            readiness.finishInitialization();
            assertThat(auth).isNotNull();
            assertThat(readiness.mandatoryReady()).isTrue();
            assertThat(readiness.status(PluginReadiness.Component.CORE)).isEqualTo(PluginReadiness.Status.READY);
            assertThat(readiness.status(PluginReadiness.Component.DATABASE)).isEqualTo(PluginReadiness.Status.READY);
            assertThat(readiness.status(PluginReadiness.Component.AUTH)).isEqualTo(PluginReadiness.Status.READY);
            assertThat(readiness.status(PluginReadiness.Component.PREMIUM_BRIDGE)).isEqualTo(PluginReadiness.Status.UNAVAILABLE);
            assertThat(readiness.premiumBridgeReady()).isFalse();
        } finally {
            database.close();
        }
    }

    @Test
    void unrepairedInvalidYamlKeepsFilenameLineAndColumn() throws Exception {
        Files.writeString(temp.resolve("premium.yml"), YamlRepairTest.productionInvalidConfig(), StandardCharsets.UTF_8);
        try {
            YamlSupport.load(temp.resolve("premium.yml"));
            throw new AssertionError("expected YamlSyntaxException");
        } catch (YamlSyntaxException ex) {
            assertThat(ex.fileName()).isEqualTo("premium.yml");
            assertThat(ex.line()).isEqualTo(32);
            assertThat(ex.column()).isEqualTo(20);
            assertThat(ex.getMessage()).contains("premium.yml").contains("line 32").contains("column 20");
        }
    }

    private static Path findResources() {
        Path current = Path.of("").toAbsolutePath();
        for (int i = 0; i < 6; i++) {
            Path candidate = current.resolve("paper/src/main/resources");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
            current = current.getParent();
            if (current == null) {
                break;
            }
        }
        Path workspace = Path.of("/workspace/paper/src/main/resources");
        return Files.isDirectory(workspace) ? workspace : null;
    }
}
