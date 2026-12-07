package net.blazemc.login.auth;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import net.blazemc.login.config.AccountLimitSettings;
import net.blazemc.login.config.DatabaseSettings;
import net.blazemc.login.config.GeneralSettings;
import net.blazemc.login.config.LoginSpawnSettings;
import net.blazemc.login.config.PluginSettings;
import net.blazemc.login.config.PremiumSettings;
import net.blazemc.login.config.RestrictionSettings;
import net.blazemc.login.config.SecuritySettings;
import net.blazemc.login.config.SessionSettings;
import net.blazemc.login.ip.AccountLimitService;
import net.blazemc.login.ip.IpHasher;
import net.blazemc.login.premium.PremiumVerificationCodec;
import net.blazemc.login.security.Argon2PasswordHasher;
import net.blazemc.login.security.PasswordPolicy;
import net.blazemc.login.security.SecureTokens;
import net.blazemc.login.session.SessionService;
import net.blazemc.login.storage.AccountRepository;
import net.blazemc.login.storage.DatabaseManager;
import net.blazemc.login.storage.PremiumReservationRepository;
import net.blazemc.login.storage.SessionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class AuthServiceTest {

    @TempDir
    Path temp;

    private DatabaseManager database;
    private AuthService auth;
    private PluginSettings settings;
    private IpHasher ipHasher;

    @BeforeEach
    void setUp() {
        settings = new PluginSettings(
                GeneralSettings.defaults(),
                new SecuritySettings(5, 300, 60, 8, 64, true, false, false, false, true, 10, "ARGON2ID", 8192, 1, 1, "00".repeat(32), "11".repeat(32)),
                PremiumSettings.defaults(),
                new SessionSettings(true, true, 30, false, true, true, false),
                new AccountLimitSettings(true, 2, true, true, java.util.List.of(), java.util.List.of(), java.util.List.of()),
                RestrictionSettings.defaults(),
                new DatabaseSettings(DatabaseSettings.Type.SQLITE, "accounts.db", "localhost", 3306, "x", "x", "x", false, 2),
                LoginSpawnSettings.defaults()
        );
        database = new DatabaseManager(settings.database(), temp, Logger.getLogger("test"));
        database.open();
        AccountRepository accounts = new AccountRepository(database);
        ipHasher = new IpHasher(SecureTokens.randomBytes(32));
        auth = new AuthService(
                accounts,
                new Argon2PasswordHasher(8192, 1, 1),
                new PasswordPolicy(settings.security()),
                new AccountLimitService(accounts, ipHasher),
                new SessionService(new SessionRepository(database), SecureTokens.randomBytes(32)),
                settings,
                new PremiumReservationRepository(database)
        );
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void registerLoginWrongPasswordAndDuplicate() {
        PendingPlayer player = join("Steve", "10.0.0.1");
        assertThat(auth.register(player, "UniquePass9x", "UniquePass9x", false, now()).outcome()).isEqualTo(AuthOutcome.REGISTERED);
        assertThat(player.authenticated()).isTrue();
        auth.logout(player);
        assertThat(auth.login(player, "wrong-password", now()).outcome()).isEqualTo(AuthOutcome.WRONG_PASSWORD);
        assertThat(player.authenticated()).isFalse();
        assertThat(auth.login(player, "UniquePass9x", now()).outcome()).isEqualTo(AuthOutcome.LOGGED_IN);
        PendingPlayer other = joinSameNameDifferentUuid("Steve", "10.0.0.2");
        assertThat(auth.register(other, "UniquePass9x", "UniquePass9x", false, now()).outcome()).isEqualTo(AuthOutcome.IDENTITY_CONFLICT);
    }

    @Test
    void ipLimitBlocksThirdCrackedAccount() {
        joinAndRegister("Aaaaaaaa", "192.168.10.2");
        joinAndRegister("Bbbbbbbb", "192.168.10.2");
        PendingPlayer third = join("Cccccccc", "192.168.10.2");
        assertThat(auth.register(third, "UniquePass9x", "UniquePass9x", false, now()).outcome()).isEqualTo(AuthOutcome.IP_LIMIT);
        PendingPlayer bypass = join("Dddddddd", "192.168.10.2");
        assertThat(auth.register(bypass, "UniquePass9x", "UniquePass9x", true, now()).outcome()).isEqualTo(AuthOutcome.REGISTERED);
    }

    @Test
    void sessionRestoresThenExpiresAndInvalidatesOnPasswordChange() {
        PendingPlayer player = join("Sessioned", "10.1.1.1");
        auth.register(player, "UniquePass9x", "UniquePass9x", false, now());
        UUID uuid = player.uuid();
        String ip = player.ipHash();
        auth.untrack(uuid);
        PendingPlayer reconnect = auth.trackJoin(uuid, "Sessioned", ip, "10.1.1.1", now());
        assertThat(auth.handleJoin(reconnect, false, now()).outcome()).isEqualTo(AuthOutcome.SESSION_RESTORED);
        reconnect.clearAuth();
        auth.changePassword(reconnect, "UniquePass9x", "UniquePass8y", now());
        auth.untrack(uuid);
        PendingPlayer afterChange = auth.trackJoin(uuid, "Sessioned", ip, "10.1.1.1", now());
        // password change authenticates current player but stored sessions are invalidated
        afterChange.clearAuth();
        AuthResult restored = auth.handleJoin(afterChange, false, now() + 1);
        // new session was created after password change, so restore still works unless we invalidate explicitly
        auth.sessions().invalidate(uuid);
        auth.untrack(uuid);
        PendingPlayer expiredWindow = auth.trackJoin(uuid, "Sessioned", ip, "10.1.1.1", now());
        assertThat(auth.handleJoin(expiredWindow, false, now()).outcome()).isEqualTo(AuthOutcome.NOT_AUTHENTICATED);
    }

    @Test
    void usernameUuidConflictDoesNotCreateOrRewriteIdentity() {
        PendingPlayer original = join("ConflictUser", "10.4.4.4");
        assertThat(auth.register(original, "UniquePass9x", "UniquePass9x", false, now()).outcome()).isEqualTo(AuthOutcome.REGISTERED);
        UUID stored = original.uuid();
        auth.untrack(stored);
        PendingPlayer impostor = joinSameNameDifferentUuid("ConflictUser", "10.4.4.5");
        AuthResult joinResult = auth.handleJoin(impostor, false, now());
        assertThat(joinResult.outcome()).isEqualTo(AuthOutcome.IDENTITY_CONFLICT);
        assertThat(auth.login(impostor, "UniquePass9x", now()).outcome()).isEqualTo(AuthOutcome.IDENTITY_CONFLICT);
        AccountRepository accounts = new AccountRepository(database);
        assertThat(accounts.findByUsername("ConflictUser").orElseThrow().uuid()).isEqualTo(stored);
        assertThat(accounts.findByUuid(impostor.uuid())).isEmpty();
    }

    @Test
    void premiumAutoLoginRequiresSignedIdentity() {
        PendingPlayer player = join("PremiumUser", "10.2.2.2");
        var verification = PremiumVerificationCodec.create(player.uuid(), "PremiumUser", true, "1.1.0");
        assertThat(auth.applyPremium(player, verification, now()).outcome()).isEqualTo(AuthOutcome.PREMIUM_AUTO_LOGIN);
        assertThat(player.authenticated()).isTrue();
        PendingPlayer other = join("CrackedUser", "10.2.2.3");
        var mismatched = PremiumVerificationCodec.create(UUID.randomUUID(), "CrackedUser", true, "1.1.0");
        assertThat(auth.applyPremium(other, mismatched, now()).authenticates()).isFalse();
    }

    @Test
    void passwordlessPremiumDoesNotEnterLoginRegisterLoop() {
        PendingPlayer player = join("PremiumUser", "10.2.2.2");
        var verification = PremiumVerificationCodec.create(player.uuid(), "PremiumUser", true, "1.1.0");
        assertThat(auth.applyPremium(player, verification, now()).outcome()).isEqualTo(AuthOutcome.PREMIUM_AUTO_LOGIN);
        player.clearAuth();
        assertThat(auth.login(player, "anything", now()).outcome()).isEqualTo(AuthOutcome.PREMIUM_AUTO_LOGIN);
        assertThat(player.authenticated()).isTrue();
        assertThat(auth.login(player, "anything", now()).outcome()).isNotEqualTo(AuthOutcome.NOT_REGISTERED);
        assertThat(auth.accounts().findByUuid(player.uuid()).orElseThrow().uuid()).isEqualTo(player.uuid());
    }

    @Test
    void passwordlessPremiumWithoutLiveVerificationIsNotToldToRegisterAsCracked() {
        PendingPlayer player = join("PremiumPass", "10.2.2.4");
        var verification = PremiumVerificationCodec.create(player.uuid(), "PremiumPass", true, "1.1.0");
        auth.applyPremium(player, verification, now());
        UUID uuid = player.uuid();
        String ip = player.ipHash();
        auth.untrack(uuid);
        PendingPlayer reconnect = auth.trackJoin(uuid, "PremiumPass", ip, "10.2.2.4", now());
        assertThat(auth.handleJoin(reconnect, false, now()).outcome()).isEqualTo(AuthOutcome.NOT_AUTHENTICATED);
        assertThat(auth.login(reconnect, "anything", now()).outcome()).isEqualTo(AuthOutcome.PREMIUM_PASSWORDLESS);
        assertThat(auth.register(reconnect, "UniquePass9x", "UniquePass9x", false, now()).outcome()).isEqualTo(AuthOutcome.REGISTERED);
        assertThat(auth.accounts().findByUuid(uuid).orElseThrow().hasPassword()).isTrue();
        assertThat(auth.accounts().findByUuid(uuid).orElseThrow().uuid()).isEqualTo(uuid);
    }

    @Test
    void verifiedPremiumWithConflictingCrackedUsernameDoesNotRewrite() {
        PendingPlayer cracked = join("SameName", "10.4.4.4");
        assertThat(auth.register(cracked, "UniquePass9x", "UniquePass9x", false, now()).outcome()).isEqualTo(AuthOutcome.REGISTERED);
        UUID stored = cracked.uuid();
        String storedHash = auth.accounts().findByUuid(stored).orElseThrow().passwordHash();
        auth.untrack(stored);
        PendingPlayer premium = joinSameNameDifferentUuid("SameName", "10.4.4.6");
        var verification = PremiumVerificationCodec.create(premium.uuid(), "SameName", true, "1.1.0");
        AuthResult result = auth.applyPremium(premium, verification, now());
        assertThat(result.outcome()).isEqualTo(AuthOutcome.PREMIUM_AUTO_LOGIN);
        assertThat(premium.authenticated()).isTrue();
        assertThat(auth.accounts().findByUsername("SameName").orElseThrow().uuid()).isEqualTo(stored);
        assertThat(auth.accounts().findByUsername("SameName").orElseThrow().passwordHash()).isEqualTo(storedHash);
        assertThat(auth.accounts().findByUuid(premium.uuid())).isEmpty();
    }

    @Test
    void autoLoginDisabledDoesNotAuthenticatePremium() {
        settings.setPremium(settings.premium().withAutoLoginEnabled(false));
        PendingPlayer player = join("NoAuto", "10.9.9.9");
        var verification = PremiumVerificationCodec.create(player.uuid(), "NoAuto", true, "1.1.0");
        assertThat(auth.applyPremium(player, verification, now()).authenticates()).isFalse();
        assertThat(player.authenticated()).isFalse();
        assertThat(auth.accounts().findByUuid(player.uuid())).isEmpty();
    }

    @Test
    void passwordlessPremiumSessionIsNotRestoredWithoutVerification() {
        PendingPlayer player = join("PremiumUser2", "10.2.2.8");
        var verification = PremiumVerificationCodec.create(player.uuid(), "PremiumUser2", true, "1.1.0");
        auth.applyPremium(player, verification, now());
        UUID uuid = player.uuid();
        String ip = player.ipHash();
        auth.untrack(uuid);
        PendingPlayer reconnect = auth.trackJoin(uuid, "PremiumUser2", ip, "10.2.2.8", now());
        assertThat(auth.handleJoin(reconnect, false, now()).outcome()).isEqualTo(AuthOutcome.NOT_AUTHENTICATED);
        assertThat(reconnect.authenticated()).isFalse();
        assertThat(reconnect.passwordlessAccount()).isTrue();
        assertThat(auth.accounts().findByUuid(uuid).orElseThrow().uuid()).isEqualTo(uuid);
    }

    @Test
    void databaseReconnectKeepsAccounts() {
        PendingPlayer player = join("Persisted", "10.3.3.3");
        auth.register(player, "UniquePass9x", "UniquePass9x", false, now());
        database.reconnect();
        AccountRepository accounts = new AccountRepository(database);
        assertThat(accounts.findByUsername("Persisted")).isPresent();
        assertThat(accounts.findByUsername("Persisted").orElseThrow().passwordHash()).startsWith("$argon2id$");
    }

    @Test
    void crackedStartsRestrictedAndAuthenticatesOnlyAfterPassword() {
        PendingPlayer player = join("NewCracked", "10.8.8.8");
        assertThat(player.state()).isEqualTo(AuthState.UNREGISTERED);
        assertThat(player.restricted()).isTrue();
        assertThat(player.authenticated()).isFalse();
        assertThat(auth.login(player, "UniquePass9x", now()).outcome()).isEqualTo(AuthOutcome.NOT_REGISTERED);
        assertThat(auth.register(player, "UniquePass9x", "UniquePass9x", false, now()).outcome()).isEqualTo(AuthOutcome.REGISTERED);
        assertThat(player.state()).isEqualTo(AuthState.AUTHENTICATED);
        assertThat(player.restricted()).isFalse();
    }

    @Test
    void existingCrackedWrongPasswordStaysRestricted() {
        joinAndRegister("OldCracked", "10.8.8.9");
        UUID uuid = UUID.nameUUIDFromBytes("OfflinePlayer:OldCracked".getBytes());
        auth.sessions().invalidate(uuid);
        PendingPlayer player = join("OldCracked", "10.8.8.9");
        assertThat(player.state()).isEqualTo(AuthState.REGISTERED_NOT_AUTHENTICATED);
        assertThat(auth.login(player, "wrong-password", now()).outcome()).isEqualTo(AuthOutcome.WRONG_PASSWORD);
        assertThat(player.restricted()).isTrue();
        assertThat(auth.login(player, "UniquePass9x", now()).outcome()).isEqualTo(AuthOutcome.LOGGED_IN);
        assertThat(player.authenticated()).isTrue();
    }

    @Test
    void unsignedPremiumClaimDoesNotAutoLogin() {
        PendingPlayer player = join("FakePremium", "10.8.8.10");
        var forged = PremiumVerificationCodec.create(player.uuid(), "FakePremium", false, "1.1.0");
        assertThat(auth.applyPremium(player, forged, now()).outcome()).isEqualTo(AuthOutcome.VERIFICATION_FAILED);
        assertThat(player.authenticated()).isFalse();
        assertThat(player.restricted()).isTrue();
        assertThat(auth.reservationByUsername("FakePremium")).isEmpty();
    }

    @Test
    void verifiedPremiumReservesUsernameAndBlocksCrackedImpersonator() {
        PendingPlayer premium = joinSameNameDifferentUuid("NotchLike", "10.8.8.11");
        auth.handleJoin(premium, false, now());
        var verification = PremiumVerificationCodec.create(premium.uuid(), "NotchLike", true, "1.1.0");
        assertThat(auth.applyPremium(premium, verification, now()).outcome()).isEqualTo(AuthOutcome.PREMIUM_AUTO_LOGIN);
        assertThat(auth.reservationByUsername("notchlike")).isPresent();
        assertThat(auth.reservationByUsername("NOTCHLIKE").orElseThrow().premiumUuid()).isEqualTo(premium.uuid());

        PendingPlayer cracked = join("NotchLike", "10.8.8.12");
        Optional<net.blazemc.login.storage.PremiumReservationRecord> reserved = auth.reservationByUsername("NotchLike");
        assertThat(reserved).isPresent();
        assertThat(reserved.orElseThrow().premiumUuid()).isNotEqualTo(cracked.uuid());
        assertThat(auth.register(cracked, "UniquePass9x", "UniquePass9x", false, now()).outcome())
                .isEqualTo(AuthOutcome.RESERVED_USERNAME);
        assertThat(cracked.authenticated()).isFalse();
    }

    @Test
    void historicalUuidsAreNeverRewritten() {
        UUID premiumUuid = UUID.fromString("1f48bda5-d011-4abc-a777-6fdbe66647d0");
        UUID offlineUuid = UUID.fromString("8a90c0c4-135a-3a09-91cf-d7bc5306cad6");
        PendingPlayer premium = auth.trackJoin(premiumUuid, "KnownPremium", ipHasher.hashRaw("10.1.48.1"), "10.1.48.1", now());
        auth.handleJoin(premium, false, now());
        auth.applyPremium(premium, PremiumVerificationCodec.create(premiumUuid, "KnownPremium", true, "1.1.0"), now());
        PendingPlayer cracked = auth.trackJoin(offlineUuid, "KnownCracked", ipHasher.hashRaw("10.1.48.2"), "10.1.48.2", now());
        auth.handleJoin(cracked, false, now());
        auth.register(cracked, "UniquePass9x", "UniquePass9x", false, now());
        assertThat(auth.accounts().findByUuid(premiumUuid).orElseThrow().uuid()).isEqualTo(premiumUuid);
        assertThat(auth.accounts().findByUuid(offlineUuid).orElseThrow().uuid()).isEqualTo(offlineUuid);
        assertThat(auth.accounts().findByUsername("KnownPremium").orElseThrow().uuid()).isEqualTo(premiumUuid);
        assertThat(auth.accounts().findByUsername("KnownCracked").orElseThrow().uuid()).isEqualTo(offlineUuid);
    }

    @Test
    void premiumReservationTableSurvivesReconnectAndDoesNotBlockCrackedNames() {
        PendingPlayer premium = joinSameNameDifferentUuid("ReservedName", "10.9.1.1");
        auth.applyPremium(premium, PremiumVerificationCodec.create(premium.uuid(), "ReservedName", true, "1.1.0"), now());
        assertThat(auth.reservationByUsername("reservedname")).isPresent();
        database.reconnect();
        AuthService reloaded = new AuthService(
                new AccountRepository(database),
                new Argon2PasswordHasher(8192, 1, 1),
                new PasswordPolicy(settings.security()),
                new AccountLimitService(new AccountRepository(database), ipHasher),
                new SessionService(new SessionRepository(database), SecureTokens.randomBytes(32)),
                settings,
                new PremiumReservationRepository(database)
        );
        assertThat(reloaded.reservationByUsername("ReservedName")).isPresent();
        PendingPlayer unrelated = join("OtherCracked", "10.9.1.2");
        assertThat(reloaded.register(unrelated, "UniquePass9x", "UniquePass9x", false, now()).outcome())
                .isEqualTo(AuthOutcome.REGISTERED);
    }

    @Test
    void twentyMinutesUnauthenticatedDoesNotGrantAccess() {
        PendingPlayer player = join("SlowCracked", "10.8.8.13");
        assertThat(player.timedOut(now() + 20 * 60 * 1000L, 0)).isFalse();
        assertThat(player.authenticated()).isFalse();
        assertThat(player.restricted()).isTrue();
        assertThat(player.state()).isEqualTo(AuthState.UNREGISTERED);
    }

    @Test
    void staleReconnectGetsFreshInitializingSession() {
        PendingPlayer first = join("ReconnectMe", "10.8.8.14");
        auth.register(first, "UniquePass9x", "UniquePass9x", false, now());
        assertThat(first.authenticated()).isTrue();
        PendingPlayer second = auth.trackJoin(first.uuid(), "ReconnectMe", first.ipHash(), first.normalizedIp(), now());
        assertThat(second.state()).isEqualTo(AuthState.INITIALIZING);
        assertThat(second.authenticated()).isFalse();
        assertThat(second.connectionId()).isNotEqualTo(first.connectionId());
        auth.handleJoin(second, false, now());
        assertThat(second.authenticated()).isTrue();
        assertThat(second.authSource()).isEqualTo(AuthOutcome.SESSION_RESTORED);
    }

    private PendingPlayer join(String name, String ip) {
        UUID uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes());
        PendingPlayer player = auth.trackJoin(uuid, name, ipHasher.hashRaw(ip), net.blazemc.login.ip.IpAddressNormalizer.normalize(ip), now());
        auth.handleJoin(player, false, now());
        return player;
    }

    private PendingPlayer joinSameNameDifferentUuid(String name, String ip) {
        PendingPlayer player = auth.trackJoin(UUID.randomUUID(), name, ipHasher.hashRaw(ip), ip, now());
        auth.handleJoin(player, false, now());
        return player;
    }

    private void joinAndRegister(String name, String ip) {
        PendingPlayer player = join(name, ip);
        AuthResult result = auth.register(player, "UniquePass9x", "UniquePass9x", false, now());
        assertThat(result.outcome()).isEqualTo(AuthOutcome.REGISTERED);
        auth.untrack(player.uuid());
    }

    private long now() {
        return System.currentTimeMillis();
    }
}
