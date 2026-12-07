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

    /**
     * Overlay {@code config.yml} premium flags. A boolean {@code auto-login}
     * is the enabled switch. A nested mapping keeps {@code enabled} and
     * {@code success-message} (boolean, not the lang string).
     */
    public PremiumSettings overlayConfig(java.util.Map<String, Object> general) {
        Object node = YamlSupport.value(general, "premium.auto-login", null);
        boolean enabled = autoLoginEnabled;
        if (node instanceof Boolean flag) {
            enabled = flag;
        } else if (node instanceof java.util.Map<?, ?>) {
            enabled = YamlSupport.bool(general, "premium.auto-login.enabled", autoLoginEnabled);
        }
        return new PremiumSettings(
                enabled,
                YamlSupport.bool(general, "premium.auto-login.success-message", successMessage),
                YamlSupport.bool(general, "premium.auto-login.require-verified-identity", requireVerifiedIdentity),
                YamlSupport.bool(general, "premium.auto-login.bypass-password", bypassPassword),
                bridgeEnabled,
                channel,
                maxMessageAgeSeconds,
                waitForBridgeMillis,
                sharedSecretHex,
                YamlSupport.bool(general, "premium.auth-lobby-first", authLobbyFirst)
        );
    }
}
