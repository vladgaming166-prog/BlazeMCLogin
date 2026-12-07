package net.blazemc.login.paper.listener;

import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import net.blazemc.login.auth.AuthOutcome;
import net.blazemc.login.auth.AuthResult;
import net.blazemc.login.auth.AuthState;
import net.blazemc.login.auth.PendingPlayer;
import net.blazemc.login.config.AccountLimitSettings;
import net.blazemc.login.ip.IpAddressNormalizer;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.paper.PaperPlayers;
import net.blazemc.login.paper.auth.PremiumJoinPolicy;
import net.blazemc.login.paper.lobby.AuthLobbyService;
import net.blazemc.login.premium.PlayerIdentities;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class JoinQuitListener implements Listener {

    private final BlazeMCLoginPlugin plugin;

    public JoinQuitListener(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String ip;
        try {
            ip = PaperPlayers.normalizedIp(player);
        } catch (RuntimeException ex) {
            ip = "0.0.0.0";
        }
        if (isBlacklisted(ip)) {
            player.kick(plugin.messages().component("kick.blacklisted", Map.of()));
            return;
        }
        if (plugin.auth() == null) {
            plugin.getLogger().severe("[auth] join with no auth service name=" + player.getName());
            player.kick(plugin.messages().component("error.database", Map.of()));
            return;
        }
        PendingPlayer pending = plugin.auth().pending(player.getUniqueId());
        if (pending == null) {
            plugin.getLogger().severe("[auth] join without prelogin session name=" + player.getName()
                    + " paperUuid=" + player.getUniqueId() + " fail-closed initializing");
            String ipHash = plugin.ipHasher().hashNormalized(ip);
            pending = plugin.auth().trackJoin(player.getUniqueId(), player.getName(), ipHash, ip, System.currentTimeMillis());
        }
        applyCapturedSpawn(player, pending);
        freezeAtCurrent(player, pending);
        logJoin(player, pending);
        if (pending.authenticated()) {
            plugin.prompts().onAuthenticated(player);
            plugin.authLobby().sendToDefaultLobby(player, pending);
            return;
        }
        if (PaperPlayers.hasBypassLogin(player)) {
            plugin.getLogger().info("[auth] bypass.login name=" + player.getName()
                    + " conn=" + pending.connectionId());
            pending.markAuthenticated(AuthOutcome.BYPASS);
            plugin.prompts().onAuthenticated(player);
            plugin.authLobby().sendToDefaultLobby(player, pending);
            return;
        }
        if (pending.identifyCompleted()) {
            AuthOutcome outcome = resultWasConflict(pending) ? AuthOutcome.IDENTITY_CONFLICT : AuthOutcome.NOT_AUTHENTICATED;
            afterJoin(player, pending, AuthResult.of(outcome));
            return;
        }
        PendingPlayer current = pending;
        int generation = current.generation();
        plugin.workers().database().execute(() -> {
            AuthResult result;
            try {
                result = plugin.auth().handleJoin(current, false, System.currentTimeMillis());
            } catch (RuntimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "[auth] database lookup failed player=" + player.getName()
                        + " paperUuid=" + player.getUniqueId() + " fail-closed", ex);
                current.markFailed();
                result = AuthResult.of(AuthOutcome.DATABASE_ERROR);
            }
            AuthResult joinResult = result;
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (!current.isCurrentGeneration(generation) || !player.isOnline()) {
                    plugin.getLogger().info("[auth] stale join callback ignored conn=" + current.connectionId()
                            + " generation=" + generation);
                    return;
                }
                afterJoin(player, current, joinResult);
            });
        });
    }

    private boolean isBlacklisted(String normalizedIp) {
        AccountLimitSettings limits = plugin.settings().accountLimits();
        if (limits.blacklist() == null || limits.blacklist().isEmpty()) {
            return false;
        }
        String ipHash = plugin.ipHasher().hashNormalized(normalizedIp);
        for (String entry : limits.blacklist()) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            if (entry.trim().equalsIgnoreCase(ipHash)) {
                return true;
            }
            try {
                if (IpAddressNormalizer.normalize(entry).equals(normalizedIp)) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                if (entry.trim().equalsIgnoreCase(normalizedIp)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void applyCapturedSpawn(Player player, PendingPlayer pending) {
        AuthLobbyService.CapturedSpawn original = plugin.authLobby().takeOriginalSpawn(player.getUniqueId());
        if (original != null && original.world() != null && !original.world().isBlank()) {
            pending.captureJoinLocation(original.world(), original.x(), original.y(), original.z(),
                    original.yaw(), original.pitch());
            return;
        }
        Location loc = player.getLocation();
        String world = loc.getWorld() == null ? "world" : loc.getWorld().getName();
        pending.captureJoinLocation(world, loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch());
    }

    private void freezeAtCurrent(Player player, PendingPlayer pending) {
        Location loc = player.getLocation();
        if (loc.getWorld() == null) {
            return;
        }
        pending.freezeAt(loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch());
        if (plugin.authLobby().isAuthWorld(loc.getWorld())) {
            pending.markSentToAuthLobby();
        }
    }

    private void afterJoin(Player player, PendingPlayer pending, AuthResult result) {
        if (!player.isOnline()) {
            return;
        }
        logIdentity(player, pending, result);
        if (result.outcome() == AuthOutcome.ACCOUNT_LOCKED) {
            player.kick(plugin.messages().component("kick.locked", Map.of()));
            return;
        }
        if (result.outcome() == AuthOutcome.DATABASE_ERROR) {
            pending.markFailed();
            player.sendMessage(plugin.messages().component("error.database", Map.of()));
            plugin.authLobby().sendToAuthLobby(player, pending);
            return;
        }
        if (result.authenticates() || pending.authenticated()) {
            pending.markWaitingForPremiumVerdict(false);
            if (pending.authSource() == AuthOutcome.PREMIUM_AUTO_LOGIN) {
                finishPremiumAutoLogin(player, pending);
                return;
            }
            plugin.prompts().onAuthenticated(player);
            plugin.authLobby().sendToDefaultLobby(player, pending);
            return;
        }
        boolean waitForPremium = PremiumJoinPolicy.shouldWaitForBridge(plugin, player);
        if (!waitForPremium || plugin.settings().premium().authLobbyFirst()) {
            plugin.authLobby().sendToAuthLobby(player, pending);
        }
        if (waitForPremium) {
            if (!pending.markPromptWaitScheduled()) {
                return;
            }
            pending.markWaitingForPremiumVerdict(true);
            int wait = Math.max(0, plugin.settings().premium().waitForBridgeMillis());
            plugin.getLogger().info("[auth] waiting " + wait + "ms for premium HMAC conn="
                    + pending.connectionId() + " player=" + player.getName());
            int generation = pending.generation();
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline() || !pending.isCurrentGeneration(generation) || pending.authenticated()) {
                    pending.markWaitingForPremiumVerdict(false);
                    return;
                }
                pending.markWaitingForPremiumVerdict(false);
                plugin.getLogger().warning("[auth] premium-bridge missing conn=" + pending.connectionId()
                        + " player=" + player.getName()
                        + " paperUuid=" + player.getUniqueId()
                        + " state=" + pending.state()
                        + " autoLogin=" + plugin.settings().premium().autoLoginEnabled()
                        + " fail-closed no premium auto-auth");
                plugin.authLobby().sendToAuthLobby(player, pending);
                if (resultWasConflict(pending) || pending.state() == AuthState.FAILED) {
                    pending.markFailed();
                    player.sendMessage(plugin.messages().component("error.premium-unverified", Map.of()));
                    return;
                }
                if (pending.registeredAccount() && !pending.passwordlessAccount()) {
                    pending.transitionTo(AuthState.REGISTERED_NOT_AUTHENTICATED);
                } else {
                    pending.transitionTo(AuthState.UNREGISTERED);
                }
                plugin.prompts().showImmediate(player, pending);
            }, Math.max(1L, wait / 50L));
            return;
        }
        if (result.outcome() == AuthOutcome.IDENTITY_CONFLICT) {
            pending.markFailed();
            player.sendMessage(plugin.messages().component("error.identity-conflict", Map.of()));
            plugin.authLobby().sendToAuthLobby(player, pending);
            return;
        }
        plugin.prompts().showImmediate(player, pending);
    }

    private static boolean resultWasConflict(PendingPlayer pending) {
        return pending.state() == AuthState.IDENTIFYING && pending.identifyCompleted() && !pending.registeredAccount();
    }

    private void finishPremiumAutoLogin(Player player, PendingPlayer pending) {
        if (pending.postAuthTeleported()) {
            return;
        }
        plugin.prompts().onAuthenticated(player);
        plugin.prompts().showPremiumSuccess(player);
        plugin.authLobby().sendToDefaultLobby(player, pending, PremiumJoinPolicy.premiumLobbyDelayTicks(plugin));
        plugin.kickReservedImpersonators(player.getName(), player.getUniqueId());
    }

    private void logJoin(Player player, PendingPlayer pending) {
        plugin.getLogger().info("[auth] join conn=" + pending.connectionId()
                + " name=" + player.getName()
                + " paperUuid=" + player.getUniqueId()
                + " state=" + pending.state()
                + " identified=" + pending.identifyCompleted()
                + " authed=" + pending.authenticated()
                + " world=" + (player.getWorld() == null ? "none" : player.getWorld().getName()));
    }

    private void logIdentity(Player player, PendingPlayer pending, AuthResult result) {
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        UUID offline = PlayerIdentities.offlineUuid(name);
        plugin.getLogger().info("[auth] identified conn=" + pending.connectionId()
                + " player=" + name
                + " paperUuid=" + uuid
                + " offlineUuid=" + offline
                + " detected=" + (PlayerIdentities.matchesOfflineUuid(uuid, name) ? "CRACKED" : "PREMIUM-OR-FORWARDED")
                + " state=" + pending.state()
                + " outcome=" + result.outcome()
                + " registered=" + pending.registeredAccount()
                + " accountKnown=" + pending.accountKnown()
                + " existing=" + (result.account() == null ? "none" : result.account().uuid() + "/" + result.account().accountType()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cleanup(event.getPlayer());
    }

    @EventHandler
    public void onKick(PlayerKickEvent event) {
        cleanup(event.getPlayer());
    }

    private void cleanup(Player player) {
        UUID uuid = player.getUniqueId();
        if (plugin.auth() != null) {
            plugin.auth().untrack(uuid);
        }
        plugin.prompts().forget(uuid);
        plugin.authLobby().forget(uuid);
    }
}
