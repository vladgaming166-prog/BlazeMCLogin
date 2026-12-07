package net.blazemc.login.auth;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.blazemc.login.config.PluginSettings;
import net.blazemc.login.ip.AccountLimitService;
import net.blazemc.login.model.AccountStatus;
import net.blazemc.login.model.AccountType;
import net.blazemc.login.premium.PremiumVerification;
import net.blazemc.login.security.LoginAttemptTracker;
import net.blazemc.login.security.PasswordHasher;
import net.blazemc.login.security.PasswordPolicy;
import net.blazemc.login.security.RateLimiter;
import net.blazemc.login.session.SessionService;
import net.blazemc.login.storage.AccountRecord;
import net.blazemc.login.storage.AccountRepository;
import net.blazemc.login.storage.PremiumReservationRecord;
import net.blazemc.login.storage.PremiumReservationRepository;
import net.blazemc.login.storage.SessionRecord;

public final class AuthService {

    private final AccountRepository accounts;
    private final PasswordHasher hasher;
    private final PasswordPolicy policy;
    private final AccountLimitService limits;
    private final SessionService sessions;
    private final PluginSettings settings;
    private final RateLimiter rateLimiter;
    private final LoginAttemptTracker attempts;
    private final PremiumReservationRepository reservations;
    private final ConcurrentHashMap<UUID, PendingPlayer> online = new ConcurrentHashMap<>();

    public AuthService(
            AccountRepository accounts,
            PasswordHasher hasher,
            PasswordPolicy policy,
            AccountLimitService limits,
            SessionService sessions,
            PluginSettings settings
    ) {
        this(accounts, hasher, policy, limits, sessions, settings, null);
    }

    public AuthService(
            AccountRepository accounts,
            PasswordHasher hasher,
            PasswordPolicy policy,
            AccountLimitService limits,
            SessionService sessions,
            PluginSettings settings,
            PremiumReservationRepository reservations
    ) {
        this.accounts = accounts;
        this.hasher = hasher;
        this.policy = policy;
        this.limits = limits;
        this.sessions = sessions;
        this.settings = settings;
        this.reservations = reservations;
        this.rateLimiter = new RateLimiter(settings.security().attemptsPerMinute());
        this.attempts = new LoginAttemptTracker(
                settings.security().maxLoginAttempts(),
                settings.security().lockDurationSeconds()
        );
    }

    public PendingPlayer trackJoin(UUID uuid, String username, String ipHash, String normalizedIp, long now) {
        PendingPlayer player = new PendingPlayer(uuid, username, ipHash, normalizedIp, now);
        online.put(uuid, player);
        return player;
    }

    public void untrack(UUID uuid) {
        online.remove(uuid);
    }

    public PendingPlayer pending(UUID uuid) {
        return online.get(uuid);
    }

    public boolean isAuthenticated(UUID uuid) {
        PendingPlayer pending = online.get(uuid);
        return pending != null && pending.authenticated();
    }

    public Optional<PremiumReservationRecord> reservationByUsername(String username) {
        if (reservations == null) {
            return Optional.empty();
        }
        return reservations.findByUsername(username);
    }

    public List<PremiumReservationRecord> listPremiumReservations() {
        if (reservations == null) {
            return List.of();
        }
        return reservations.listAll();
    }

    public PremiumReservationRepository reservations() {
        return reservations;
    }

    public AuthResult handleJoin(PendingPlayer player, boolean bypassLogin, long now) {
        player.transition(AuthState.INITIALIZING, AuthState.IDENTIFYING);
        if (bypassLogin) {
            player.markAuthenticated(AuthOutcome.BYPASS);
            return AuthResult.of(AuthOutcome.BYPASS);
        }
        Optional<AccountRecord> byUuid = accounts.findByUuid(player.uuid());
        Optional<AccountRecord> byName = accounts.findByUsername(player.username());
        if (byName.isPresent() && !byName.get().uuid().equals(player.uuid())) {
            player.markPasswordlessAccount(!byName.get().hasPassword());
            player.markLookupComplete();
            player.transitionTo(AuthState.IDENTIFYING);
            return AuthResult.of(AuthOutcome.IDENTITY_CONFLICT, byName.get());
        }
        Optional<AccountRecord> existing = byUuid.or(() -> byName);
        player.markPasswordlessAccount(existing.isPresent() && !existing.get().hasPassword());
        player.markAccount(existing.isPresent());
        if (existing.isPresent()) {
            AccountRecord account = existing.get();
            if (account.status() == AccountStatus.LOCKED) {
                return AuthResult.of(AuthOutcome.ACCOUNT_LOCKED, account);
            }
            Optional<SessionRecord> session = sessions.restore(account, player.ipHash(), settings.sessions(), now);
            if (session.isPresent() && account.hasPassword()) {
                accounts.save(account.withLastLogin(now, player.ipHash()).withUsername(player.username()));
                player.markAuthenticated(AuthOutcome.SESSION_RESTORED);
                return AuthResult.of(AuthOutcome.SESSION_RESTORED, account);
            }
        }
        return AuthResult.of(AuthOutcome.NOT_AUTHENTICATED, existing.orElse(null));
    }

    public AuthResult applyPremium(PendingPlayer player, PremiumVerification verification, long now) {
        if (!verification.premium()) {
            return AuthResult.of(AuthOutcome.VERIFICATION_FAILED);
        }
        if (!verification.uuid().equals(player.uuid())) {
            return AuthResult.of(AuthOutcome.VERIFICATION_FAILED);
        }
        player.markPremium(verification);
        reserveVerifiedPremium(player.username(), verification.uuid(), now);
        if (!settings.premium().autoLoginEnabled()) {
            return AuthResult.of(AuthOutcome.NOT_AUTHENTICATED);
        }
        Optional<AccountRecord> byUuid = accounts.findByUuid(player.uuid());
        Optional<AccountRecord> byName = accounts.findByUsername(player.username());
        if (byName.isPresent() && !byName.get().uuid().equals(player.uuid())) {
            // Same username, different UUID: do not migrate or overwrite. Authenticate this session only.
            player.markAccount(true);
            player.markAuthenticated(AuthOutcome.PREMIUM_AUTO_LOGIN);
            return AuthResult.of(AuthOutcome.PREMIUM_AUTO_LOGIN);
        }
        Optional<AccountRecord> existing = byUuid.or(() -> byName);
        AccountRecord account;
        if (existing.isPresent()) {
            account = existing.get().withType(AccountType.PREMIUM, verification.uuid())
                    .withUsername(player.username())
                    .withLastLogin(now, player.ipHash());
        } else {
            long time = now;
            account = new AccountRecord(
                    player.uuid(),
                    player.username(),
                    player.username().toLowerCase(Locale.ROOT),
                    AccountType.PREMIUM,
                    null,
                    null,
                    time,
                    time,
                    player.ipHash(),
                    AccountStatus.ACTIVE,
                    0,
                    verification.uuid()
            );
        }
        if (account.status() == AccountStatus.LOCKED) {
            return AuthResult.of(AuthOutcome.ACCOUNT_LOCKED, account);
        }
        accounts.save(account);
        sessions.create(account, player.ipHash(), settings.sessions(), now);
        player.markAccount(true);
        player.markAuthenticated(AuthOutcome.PREMIUM_AUTO_LOGIN);
        return AuthResult.of(AuthOutcome.PREMIUM_AUTO_LOGIN, account);
    }

    public AuthResult register(PendingPlayer player, String password, String confirm, boolean bypassIp, long now) {
        if (player.authenticated()) {
            return AuthResult.of(AuthOutcome.ALREADY_AUTHENTICATED);
        }
        if (commandBusy(player)) {
            return AuthResult.of(AuthOutcome.BUSY);
        }
        Optional<PremiumReservationRecord> reserved = reservationByUsername(player.username());
        if (reserved.isPresent() && !reserved.get().premiumUuid().equals(player.uuid())) {
            return AuthResult.of(AuthOutcome.RESERVED_USERNAME);
        }
        Optional<AccountRecord> byUuid = accounts.findByUuid(player.uuid());
        Optional<AccountRecord> byName = accounts.findByUsername(player.username());
        if (byName.isPresent() && !byName.get().uuid().equals(player.uuid())) {
            return AuthResult.of(AuthOutcome.IDENTITY_CONFLICT, byName.get());
        }
        if (byUuid.isPresent() && byUuid.get().hasPassword()) {
            return AuthResult.of(AuthOutcome.ALREADY_REGISTERED, byUuid.get());
        }
        AuthOutcome passwordIssue = mapPassword(policy.validate(password, confirm));
        if (passwordIssue != null) {
            return AuthResult.of(passwordIssue);
        }
        if (byUuid.isPresent() && !byUuid.get().hasPassword()) {
            String hash = hasher.hash(password.toCharArray());
            AccountRecord updated = byUuid.get()
                    .withPassword(hash, hasher.algorithmName(), Math.max(1, byUuid.get().passwordVersion() + 1))
                    .withLastLogin(now, player.ipHash())
                    .withUsername(player.username());
            accounts.save(updated);
            sessions.create(updated, player.ipHash(), settings.sessions(), now);
            attempts.clear(key(player));
            player.markAccount(true);
            player.markPasswordlessAccount(false);
            player.markAuthenticated(AuthOutcome.REGISTERED);
            return AuthResult.of(AuthOutcome.REGISTERED, updated);
        }
        AccountLimitService.Decision limit = limits.checkNewRegistration(
                player.normalizedIp(), AccountType.CRACKED, settings.accountLimits(), bypassIp);
        if (limit == AccountLimitService.Decision.BLACKLISTED) {
            return AuthResult.of(AuthOutcome.IP_BLACKLISTED);
        }
        if (limit == AccountLimitService.Decision.LIMIT_REACHED) {
            return AuthResult.of(AuthOutcome.IP_LIMIT);
        }
        String hash = hasher.hash(password.toCharArray());
        AccountRecord account = new AccountRecord(
                player.uuid(),
                player.username(),
                player.username().toLowerCase(Locale.ROOT),
                player.premiumVerified() ? AccountType.PREMIUM : AccountType.CRACKED,
                hash,
                hasher.algorithmName(),
                now,
                now,
                player.ipHash(),
                AccountStatus.ACTIVE,
                1,
                player.premiumVerified() ? player.uuid() : null
        );
        accounts.save(account);
        sessions.create(account, player.ipHash(), settings.sessions(), now);
        attempts.clear(key(player));
        player.markAccount(true);
        player.markPasswordlessAccount(false);
        player.markAuthenticated(AuthOutcome.REGISTERED);
        return AuthResult.of(AuthOutcome.REGISTERED, account);
    }

    public AuthResult login(PendingPlayer player, String password, long now) {
        if (player.authenticated()) {
            return AuthResult.of(AuthOutcome.ALREADY_AUTHENTICATED);
        }
        if (commandBusy(player)) {
            return AuthResult.of(AuthOutcome.BUSY);
        }
        String key = key(player);
        if (settings.security().rateLimitEnabled() && !rateLimiter.allow(key, now)) {
            return AuthResult.of(AuthOutcome.RATE_LIMITED);
        }
        if (attempts.isLocked(key, now)) {
            return AuthResult.of(AuthOutcome.ACCOUNT_LOCKED);
        }
        Optional<AccountRecord> byUuid = accounts.findByUuid(player.uuid());
        Optional<AccountRecord> byName = accounts.findByUsername(player.username());
        if (byName.isPresent() && !byName.get().uuid().equals(player.uuid())) {
            return AuthResult.of(AuthOutcome.IDENTITY_CONFLICT, byName.get());
        }
        Optional<AccountRecord> existing = byUuid.or(() -> byName);
        if (existing.isEmpty()) {
            return AuthResult.of(AuthOutcome.NOT_REGISTERED);
        }
        AccountRecord account = existing.get();
        if (account.status() == AccountStatus.LOCKED) {
            return AuthResult.of(AuthOutcome.ACCOUNT_LOCKED, account);
        }
        if (!account.hasPassword()) {
            if (settings.premium().autoLoginEnabled() && player.premiumVerified() && settings.premium().bypassPassword()
                    && player.premium() != null) {
                return applyPremium(player, player.premium(), now);
            }
            if (account.accountType() == AccountType.PREMIUM || account.premiumUuid() != null) {
                return AuthResult.of(AuthOutcome.PREMIUM_PASSWORDLESS, account);
            }
            return AuthResult.of(AuthOutcome.NOT_REGISTERED, account);
        }
        if (password == null || password.isEmpty()) {
            return AuthResult.of(AuthOutcome.PASSWORD_EMPTY);
        }
        boolean ok = hasher.verify(password.toCharArray(), account.passwordHash());
        if (!ok) {
            attempts.recordFailure(key, now);
            return AuthResult.of(AuthOutcome.WRONG_PASSWORD, account);
        }
        AccountRecord updated = account.withLastLogin(now, player.ipHash()).withUsername(player.username());
        if (hasher.needsRehash(account.passwordHash())) {
            updated = updated.withPassword(hasher.hash(password.toCharArray()), hasher.algorithmName(), account.passwordVersion());
        }
        accounts.save(updated);
        sessions.create(updated, player.ipHash(), settings.sessions(), now);
        attempts.clear(key);
        player.markAuthenticated(AuthOutcome.LOGGED_IN);
        return AuthResult.of(AuthOutcome.LOGGED_IN, updated);
    }

    public AuthResult logout(PendingPlayer player) {
        if (player == null || !player.authenticated()) {
            return AuthResult.of(AuthOutcome.NOT_AUTHENTICATED);
        }
        sessions.invalidate(player.uuid());
        player.clearAuth();
        return AuthResult.of(AuthOutcome.LOGGED_OUT);
    }

    public AuthResult changePassword(PendingPlayer player, String oldPassword, String newPassword, long now) {
        if (player == null || !player.authenticated()) {
            return AuthResult.of(AuthOutcome.NOT_AUTHENTICATED);
        }
        Optional<AccountRecord> existing = accounts.findByUuid(player.uuid());
        if (existing.isEmpty()) {
            return AuthResult.of(AuthOutcome.NOT_REGISTERED);
        }
        AccountRecord account = existing.get();
        if (account.hasPassword() && (oldPassword == null || !hasher.verify(oldPassword.toCharArray(), account.passwordHash()))) {
            return AuthResult.of(AuthOutcome.WRONG_PASSWORD, account);
        }
        AuthOutcome passwordIssue = mapPassword(policy.validate(newPassword, newPassword));
        if (passwordIssue != null) {
            return AuthResult.of(passwordIssue);
        }
        int version = account.passwordVersion() + 1;
        AccountRecord updated = account.withPassword(hasher.hash(newPassword.toCharArray()), hasher.algorithmName(), version)
                .withLastLogin(now, player.ipHash());
        accounts.save(updated);
        if (settings.sessions().invalidateOnPasswordChange()) {
            sessions.invalidate(player.uuid());
        }
        sessions.create(updated, player.ipHash(), settings.sessions(), now);
        return AuthResult.of(AuthOutcome.PASSWORD_CHANGED, updated);
    }

    public AuthResult unregister(UUID uuid) {
        sessions.invalidate(uuid);
        PendingPlayer pending = online.get(uuid);
        if (pending != null) {
            pending.clearAuth();
        }
        return accounts.delete(uuid) ? AuthResult.of(AuthOutcome.LOGGED_OUT) : AuthResult.of(AuthOutcome.NOT_REGISTERED);
    }

    public AuthResult resetPassword(UUID uuid) {
        Optional<AccountRecord> existing = accounts.findByUuid(uuid);
        if (existing.isEmpty()) {
            return AuthResult.of(AuthOutcome.NOT_REGISTERED);
        }
        AccountRecord updated = existing.get().withPassword(null, null, existing.get().passwordVersion() + 1)
                .withStatus(AccountStatus.RESET_REQUIRED);
        accounts.save(updated);
        sessions.invalidate(uuid);
        PendingPlayer pending = online.get(uuid);
        if (pending != null) {
            pending.clearAuth();
        }
        return AuthResult.of(AuthOutcome.PASSWORD_CHANGED, updated);
    }

    public AuthResult setLocked(UUID uuid, boolean locked) {
        Optional<AccountRecord> existing = accounts.findByUuid(uuid).or(() -> Optional.empty());
        if (existing.isEmpty()) {
            return AuthResult.of(AuthOutcome.NOT_REGISTERED);
        }
        AccountRecord updated = existing.get().withStatus(locked ? AccountStatus.LOCKED : AccountStatus.ACTIVE);
        accounts.save(updated);
        if (locked) {
            sessions.invalidate(uuid);
            PendingPlayer pending = online.get(uuid);
            if (pending != null) {
                pending.clearAuth();
            }
        }
        return AuthResult.of(locked ? AuthOutcome.ACCOUNT_LOCKED : AuthOutcome.LOGGED_IN, updated);
    }

    public Optional<AccountRecord> find(String nameOrUuid) {
        try {
            return accounts.findByUuid(UUID.fromString(nameOrUuid));
        } catch (RuntimeException ignored) {
            return accounts.findByUsername(nameOrUuid);
        }
    }

    public AccountRepository accounts() {
        return accounts;
    }

    private void reserveVerifiedPremium(String username, UUID premiumUuid, long now) {
        if (reservations == null || username == null || premiumUuid == null) {
            return;
        }
        reservations.reserveVerified(username, premiumUuid, now);
    }

    public SessionService sessions() {
        return sessions;
    }

    public PluginSettings settings() {
        return settings;
    }

    private boolean commandBusy(PendingPlayer player) {
        if (player.waitingForPremiumVerdict()
                || player.state() == AuthState.INITIALIZING
                || player.state() == AuthState.PREMIUM_VERIFIED) {
            return true;
        }
        return player.state() == AuthState.IDENTIFYING && !player.identifyCompleted();
    }

    private String key(PendingPlayer player) {
        return player.uuid() + "|" + player.ipHash();
    }

    private AuthOutcome mapPassword(PasswordPolicy.Failure failure) {
        if (failure == null) {
            return null;
        }
        return switch (failure) {
            case EMPTY -> AuthOutcome.PASSWORD_EMPTY;
            case TOO_SHORT -> AuthOutcome.PASSWORD_TOO_SHORT;
            case TOO_LONG -> AuthOutcome.PASSWORD_TOO_LONG;
            case TOO_COMMON -> AuthOutcome.PASSWORD_TOO_COMMON;
            case COMPLEXITY -> AuthOutcome.PASSWORD_COMPLEXITY;
            case MISMATCH -> AuthOutcome.PASSWORD_MISMATCH;
        };
    }
}
