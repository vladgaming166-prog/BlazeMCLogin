package net.blazemc.login.config;

public record PremiumSettings(
        boolean autoLoginEnabled,
        boolean successMessage,
        boolean requireVerifiedIdentity,
        boolean bypassPassword,
        boolean bridgeEnabled,
        String channel,
        int maxMessageAgeSeconds,
        int waitForBridgeMillis,
        String sharedSecretHex,
        boolean authLobbyFirst
) {
    public static PremiumSettings defaults() {
        return new PremiumSettings(
                true, true, true, true,
                true, "blazemclogin:v1",
                15, 1500, "",
                true
        );
    }

    public PremiumSettings withAutoLoginEnabled(boolean enabled) {
        return new PremiumSettings(
                enabled, successMessage, requireVerifiedIdentity, bypassPassword,
                bridgeEnabled, channel, maxMessageAgeSeconds, waitForBridgeMillis, sharedSecretHex,
                authLobbyFirst
        );
    }

    public PremiumSettings withAuthLobbyFirst(boolean enabled) {
        return new PremiumSettings(
                autoLoginEnabled, successMessage, requireVerifiedIdentity, bypassPassword,
                bridgeEnabled, channel, maxMessageAgeSeconds, waitForBridgeMillis, sharedSecretHex,
                enabled
        );
    }
}
