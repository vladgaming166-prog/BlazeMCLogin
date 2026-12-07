package net.blazemc.login.auth;

import java.util.UUID;
import net.blazemc.login.premium.PremiumVerification;

public final class PendingPlayer {

    private final UUID uuid;
    private final String username;
    private final String ipHash;
    private final String normalizedIp;
    private final long joinedAt;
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

    public PendingPlayer(UUID uuid, String username, String ipHash, String normalizedIp, long joinedAt) {
        this.uuid = uuid;
        this.username = username;
        this.ipHash = ipHash;
        this.normalizedIp = normalizedIp;
        this.joinedAt = joinedAt;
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

    public boolean authenticated() {
        return authenticated;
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

    public void markAuthenticated(AuthOutcome source) {
        this.authenticated = true;
        this.authSource = source;
        this.waitingForPremiumVerdict = false;
    }

    public void markPremium(PremiumVerification verification) {
        this.premiumVerified = true;
        this.premium = verification;
    }

    public void clearAuth() {
        this.authenticated = false;
        this.authSource = AuthOutcome.LOGGED_OUT;
        this.postAuthTeleported = false;
        this.waitingForPremiumVerdict = false;
        this.promptWaitScheduled = false;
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
    }

    public boolean accountKnown() {
        return accountKnown;
    }

    public boolean registeredAccount() {
        return registeredAccount;
    }

    public void markPasswordlessAccount(boolean passwordless) {
        this.passwordlessAccount = passwordless;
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

    public AuthState state() {
        if (authenticated && premiumVerified) {
            return AuthState.PREMIUM_VERIFIED;
        }
        if (authenticated) {
            return AuthState.AUTHENTICATED;
        }
        if (accountKnown && registeredAccount && !passwordlessAccount) {
            return AuthState.REGISTERED_NOT_AUTHENTICATED;
        }
        if (accountKnown) {
            return AuthState.UNREGISTERED;
        }
        return AuthState.UNKNOWN;
    }

    public boolean timedOut(long now, int timeoutSeconds) {
        return !authenticated && now - joinedAt >= timeoutSeconds * 1000L;
    }
}
