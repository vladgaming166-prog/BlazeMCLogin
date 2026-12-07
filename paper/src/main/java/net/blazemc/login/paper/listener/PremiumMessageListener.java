package net.blazemc.login.paper.listener;

import java.util.logging.Level;
import net.blazemc.login.PluginConstants;
import net.blazemc.login.auth.AuthResult;
import net.blazemc.login.auth.AuthState;
import net.blazemc.login.auth.PendingPlayer;
import net.blazemc.login.auth.AuthOutcome;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.paper.auth.PremiumJoinPolicy;
import net.blazemc.login.premium.PremiumVerifier;
import net.blazemc.login.premium.VerificationOutcome;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jetbrains.annotations.NotNull;

public final class PremiumMessageListener implements PluginMessageListener {

    private final BlazeMCLoginPlugin plugin;

    public PremiumMessageListener(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player, byte[] message) {
        if (!PluginConstants.CHANNEL_ID.equals(channel) && !"blazemclogin:v1".equalsIgnoreCase(channel)) {
            return;
        }
        if (!plugin.settings().premium().bridgeEnabled()) {
            plugin.debug("[auth] ignoring HMAC: bridge disabled player=" + player.getName());
            return;
        }
        plugin.workers().database().execute(() -> handle(player, message));
    }

    private void handle(Player player, byte[] message) {
        try {
            PendingPlayer pending = plugin.auth().pending(player.getUniqueId());
            PremiumVerifier.VerificationResult result = plugin.premiumVerifier().verify(
                    message,
                    plugin.premiumSecret(),
                    plugin.settings().premium(),
                    player.getUniqueId(),
                    player.getName(),
                    System.currentTimeMillis()
            );
            if (!result.accepted()) {
                plugin.getLogger().info("[auth] bridge-reject player=" + player.getName()
                        + " paperUuid=" + player.getUniqueId()
                        + " outcome=" + result.outcome()
                        + " autoLogin=" + plugin.settings().premium().autoLoginEnabled());
                if (result.outcome() == VerificationOutcome.NOT_PREMIUM
                        || result.outcome() == VerificationOutcome.UUID_MISMATCH) {
                    plugin.getServer().getScheduler().runTask(plugin, () -> {
                        PendingPlayer current = plugin.auth().pending(player.getUniqueId());
                        if (current == null || current.authenticated()) {
                            return;
                        }
                        current.markWaitingForPremiumVerdict(false);
                        if (current.registeredAccount() && !current.passwordlessAccount()) {
                            current.transitionTo(AuthState.REGISTERED_NOT_AUTHENTICATED);
                        } else {
                            current.transitionTo(AuthState.UNREGISTERED);
                        }
                        plugin.authLobby().sendToAuthLobby(player, current);
                        plugin.prompts().showImmediate(player, current);
                    });
                }
                return;
            }
            if (!plugin.settings().premium().autoLoginEnabled()) {
                plugin.getLogger().info("[auth] verified premium but auto-login disabled player=" + player.getName()
                        + " paperUuid=" + player.getUniqueId());
                if (pending != null) {
                    plugin.auth().applyPremium(pending, result.verification(), System.currentTimeMillis());
                    pending.markWaitingForPremiumVerdict(false);
                    if (pending.registeredAccount() && !pending.passwordlessAccount()) {
                        pending.transitionTo(AuthState.REGISTERED_NOT_AUTHENTICATED);
                    } else {
                        pending.transitionTo(AuthState.UNREGISTERED);
                    }
                }
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    PendingPlayer current = plugin.auth().pending(player.getUniqueId());
                    if (current != null && !current.authenticated()) {
                        plugin.prompts().showImmediate(player, current);
                    }
                });
                return;
            }
            if (pending == null) {
                plugin.getServer().getScheduler().runTask(plugin, () -> plugin.workers().database().execute(() -> {
                    PendingPlayer created = plugin.auth().pending(player.getUniqueId());
                    if (created != null && !created.authenticated()) {
                        AuthResult auth = plugin.auth().applyPremium(created, result.verification(), System.currentTimeMillis());
                        plugin.getServer().getScheduler().runTask(plugin, () -> notifyPremium(player, auth));
                    }
                }));
                return;
            }
            if (pending.authenticated()) {
                pending.markPremium(result.verification());
                pending.markWaitingForPremiumVerdict(false);
                return;
            }
            AuthResult auth = plugin.auth().applyPremium(pending, result.verification(), System.currentTimeMillis());
            plugin.getServer().getScheduler().runTask(plugin, () -> notifyPremium(player, auth));
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Premium bridge handling failed for a player", ex);
        }
    }

    private void notifyPremium(Player player, AuthResult auth) {
        if (!player.isOnline()) {
            return;
        }
        PendingPlayer pending = plugin.auth().pending(player.getUniqueId());
        if (pending != null) {
            pending.markWaitingForPremiumVerdict(false);
        }
        plugin.getLogger().info("[auth] bridge-result player=" + player.getName()
                + " paperUuid=" + player.getUniqueId()
                + " outcome=" + auth.outcome()
                + " state=" + (pending == null ? "none" : pending.state()));
        if (auth.outcome() == AuthOutcome.PREMIUM_AUTO_LOGIN && auth.account() == null) {
            plugin.getLogger().severe("[identity] verified premium username matches a stored account with a different UUID; "
                    + "session authenticated in-memory without modifying or migrating the stored record player="
                    + player.getName() + " paperUuid=" + player.getUniqueId());
        }
        if (!auth.authenticates()) {
            if (pending != null && !pending.authenticated()) {
                plugin.authLobby().sendToAuthLobby(player, pending);
                plugin.prompts().showImmediate(player, pending);
            }
            return;
        }
        if (pending != null && pending.postAuthTeleported()) {
            return;
        }
        plugin.prompts().onAuthenticated(player);
        plugin.prompts().showPremiumSuccess(player);
        if (pending != null) {
            plugin.authLobby().sendToDefaultLobby(player, pending, PremiumJoinPolicy.premiumLobbyDelayTicks(plugin));
            plugin.kickReservedImpersonators(player.getName(), player.getUniqueId());
        }
    }
}
