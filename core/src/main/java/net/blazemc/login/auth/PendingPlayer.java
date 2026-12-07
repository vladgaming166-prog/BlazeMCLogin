package net.blazemc.login.auth;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.blazemc.login.premium.PremiumVerification;

public final class PendingPlayer {

    private final UUID uuid;
    private final String username;
    private final String ipHash;
    private final String normalizedIp;
    private final long joinedAt;
    private final UUID connectionId;
    private final AtomicInteger generation = new AtomicInteger(1);
    private volatile AuthState state = AuthState.INITIALIZING;
    private volatile boolean authenticated;
    private volatile boolean premiumVerified;
    private volatile AuthOutcome authSource;
    private volatile PremiumVerification premium;
    private volatile String frozenWorld;
    private volatile double frozenX;
    private volatile double frozenY;
    private volatile double frozenZ;
    private volatile float frozenYaw;
    private volatile float frozenPitch;
    private volatile boolean allowNextPluginTeleport;
    private volatile boolean sentToAuthLobby;
    private volatile boolean postAuthTeleported;
    private volatile boolean joinLocationSet;
    private volatile String joinWorld;
    private volatile double joinX;
    private volatile double joinY;
    private volatile double joinZ;
    private volatile float joinYaw;
    private volatile float joinPitch;
    private volatile boolean accountKnown;
    private volatile boolean registeredAccount;
    private volatile boolean waitingForPremiumVerdict;
    private volatile boolean promptWaitScheduled;
    private volatile boolean passwordlessAccount;
    private volatile boolean identifyCompleted;
    private volatile boolean commandInFlight;

    public PendingPlayer(UUID uuid, String username, String ipHash, String normalizedIp, long joinedAt) {
        this(uuid, username, ipHash, normalizedIp, joinedAt, UUID.randomUUID());
    }

    public PendingPlayer(UUID uuid, String username, String ipHash, String normalizedIp, long joinedAt, UUID connectionId) {
        this.uuid = uuid;
        this.username = username;
        this.ipHash = ipHash;
        this.normalizedIp = normalizedIp;
        this.joinedAt = joinedAt;
        this.connectionId = connectionId == null ? UUID.randomUUID() : connectionId;
    }

    public UUID uuid() {
        return uuid;
    }

    public String username() {
        return username;
    }

    public String ipHash() {
        return ipHash;
    }

    public String normalizedIp() {
        return normalizedIp;
    }

    public long joinedAt() {
        return joinedAt;
    }

    public UUID connectionId() {
        return connectionId;
    }

    public int generation() {
        return generation.get();
    }

    public boolean isCurrentGeneration(int expected) {
        return generation.get() == expected;
    }

    public boolean authenticated() {
        return state == AuthState.AUTHENTICATED || authenticated;
    }

    public boolean restricted() {
        return state.restricted();
    }

    public boolean premiumVerified() {
        return premiumVerified;
    }

    public AuthOutcome authSource() {
        return authSource;
    }

    public PremiumVerification premium() {
        return premium;
    }

    public synchronized boolean transitionTo(AuthState next) {
        if (next == null || !state.canTransitionTo(next)) {
            return false;
        }
        this.state = next;
        this.authenticated = next == AuthState.AUTHENTICATED;
        if (next == AuthState.AUTHENTICATED || next == AuthState.FAILED || next == AuthState.UNREGISTERED
                || next == AuthState.REGISTERED_NOT_AUTHENTICATED) {
            this.waitingForPremiumVerdict = false;
        }
        return true;
    }

    public synchronized boolean transition(AuthState expected, AuthState next) {
        if (state != expected) {
            return false;
        }
        return transitionTo(next);
    }

    public void markAuthenticated(AuthOutcome source) {
        this.authSource = source;
        if (!transitionTo(AuthState.AUTHENTICATED) && state != AuthState.AUTHENTICATED) {
            return;
        }
        this.authenticated = true;
        this.waitingForPremiumVerdict = false;
    }

    public void markPremium(PremiumVerification verification) {
        this.premiumVerified = true;
        this.premium = verification;
        if (state == AuthState.IDENTIFYING || state == AuthState.INITIALIZING
                || state == AuthState.UNREGISTERED || state == AuthState.REGISTERED_NOT_AUTHENTICATED) {
            transitionTo(AuthState.PREMIUM_VERIFIED);
        }
    }

    public void markFailed() {
        transitionTo(AuthState.FAILED);
        this.waitingForPremiumVerdict = false;
    }

    public void clearAuth() {
        this.authenticated = false;
        this.authSource = AuthOutcome.LOGGED_OUT;
        this.postAuthTeleported = false;
        this.waitingForPremiumVerdict = false;
        this.promptWaitScheduled = false;
        if (passwordlessAccount || !registeredAccount) {
            transitionTo(AuthState.UNREGISTERED);
        } else {
            transitionTo(AuthState.REGISTERED_NOT_AUTHENTICATED);
        }
    }

    public void freezeAt(String world, double x, double y, double z, float yaw, float pitch) {
        this.frozenWorld = world;
        this.frozenX = x;
        this.frozenY = y;
        this.frozenZ = z;
        this.frozenYaw = yaw;
        this.frozenPitch = pitch;
    }

    public void captureJoinLocation(String world, double x, double y, double z, float yaw, float pitch) {
        if (joinLocationSet) {
            return;
        }
        this.joinLocationSet = true;
        this.joinWorld = world;
        this.joinX = x;
        this.joinY = y;
        this.joinZ = z;
        this.joinYaw = yaw;
        this.joinPitch = pitch;
    }

    public boolean hasJoinLocation() {
        return joinLocationSet && joinWorld != null && !joinWorld.isBlank();
    }

    public String joinWorld() {
        return joinWorld;
    }

    public double joinX() {
        return joinX;
    }

    public double joinY() {
        return joinY;
    }

    public double joinZ() {
        return joinZ;
    }

    public float joinYaw() {
        return joinYaw;
    }

    public float joinPitch() {
        return joinPitch;
    }

    public String frozenWorld() {
        return frozenWorld;
    }

    public double frozenX() {
        return frozenX;
    }

    public double frozenY() {
        return frozenY;
    }

    public double frozenZ() {
        return frozenZ;
    }

    public float frozenYaw() {
        return frozenYaw;
    }

    public float frozenPitch() {
        return frozenPitch;
    }

    public void allowNextPluginTeleport() {
        this.allowNextPluginTeleport = true;
    }

    public boolean consumePluginTeleportPermit() {
        if (allowNextPluginTeleport) {
            allowNextPluginTeleport = false;
            return true;
        }
        return false;
    }

    public void markSentToAuthLobby() {
        this.sentToAuthLobby = true;
    }

    public boolean sentToAuthLobby() {
        return sentToAuthLobby;
    }

    public boolean markPostAuthTeleported() {
        if (postAuthTeleported) {
            return false;
        }
        postAuthTeleported = true;
        return true;
    }

    public boolean postAuthTeleported() {
        return postAuthTeleported;
    }

    public void markAccount(boolean registered) {
        this.accountKnown = true;
        this.registeredAccount = registered;
        this.identifyCompleted = true;
        if (authenticated || state == AuthState.AUTHENTICATED || state == AuthState.FAILED
                || state == AuthState.PREMIUM_VERIFIED) {
            return;
        }
        if (registered && !passwordlessAccount) {
            transitionTo(AuthState.REGISTERED_NOT_AUTHENTICATED);
        } else {
            transitionTo(AuthState.UNREGISTERED);
        }
    }

    public boolean accountKnown() {
        return accountKnown;
    }

    public boolean registeredAccount() {
        return registeredAccount;
    }

    public boolean identifyCompleted() {
        return identifyCompleted;
    }

    public void markLookupComplete() {
        this.identifyCompleted = true;
        this.accountKnown = true;
    }

    public void markPasswordlessAccount(boolean passwordless) {
        this.passwordlessAccount = passwordless;
        if (passwordless && state == AuthState.REGISTERED_NOT_AUTHENTICATED) {
            transitionTo(AuthState.UNREGISTERED);
        }
    }

    public boolean passwordlessAccount() {
        return passwordlessAccount;
    }

    public void markWaitingForPremiumVerdict(boolean waiting) {
        this.waitingForPremiumVerdict = waiting;
        if (!waiting) {
            this.promptWaitScheduled = false;
        }
    }

    public boolean waitingForPremiumVerdict() {
        return waitingForPremiumVerdict;
    }

    public boolean markPromptWaitScheduled() {
        if (promptWaitScheduled) {
            return false;
        }
        promptWaitScheduled = true;
        return true;
    }

    public boolean tryBeginCommand() {
        synchronized (this) {
            if (commandInFlight) {
                return false;
            }
            commandInFlight = true;
            return true;
        }
    }

    public void endCommand() {
        commandInFlight = false;
    }

    public AuthState state() {
        return state;
    }

    public boolean timedOut(long now, int timeoutSeconds) {
        if (timeoutSeconds <= 0 || authenticated()) {
            return false;
        }
        return now - joinedAt >= timeoutSeconds * 1000L;
    }
}
