package net.blazemc.login.paper.listener;

import java.util.Map;
import java.util.UUID;
import net.blazemc.login.auth.AuthOutcome;
import net.blazemc.login.auth.AuthResult;
import net.blazemc.login.auth.PendingPlayer;
import net.blazemc.login.config.AccountLimitSettings;
import net.blazemc.login.ip.IpAddressNormalizer;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.paper.PaperPlayers;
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
        String ipHash = plugin.ipHasher().hashNormalized(ip);
        PendingPlayer pending = plugin.auth().trackJoin(player.getUniqueId(), player.getName(), ipHash, ip, System.currentTimeMillis());
        applyCapturedSpawn(player, pending);
        freezeAtCurrent(player, pending);
        plugin.workers().database().execute(() -> {
            AuthResult result = plugin.auth().handleJoin(pending, PaperPlayers.hasBypassLogin(player), System.currentTimeMillis());
            if (result.outcome() == AuthOutcome.IDENTITY_CONFLICT && result.account() != null) {
                plugin.getLogger().severe("[identity] conflict player=" + player.getName()
                        + " serverUuid=" + player.getUniqueId()
                        + " storedUuid=" + result.account().uuid()
                        + " storedType=" + result.account().accountType()
                        + " action=preserved-stored-record");
            }
            plugin.getServer().getScheduler().runTask(plugin, () -> afterJoin(player, pending, result));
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
        logIdentity(player, result);
        if (result.outcome() == AuthOutcome.ACCOUNT_LOCKED) {
            player.kick(plugin.messages().component("kick.locked", Map.of()));
            return;
        }
        if (result.authenticates() || pending.authenticated()) {
            plugin.prompts().onAuthenticated(player);
            plugin.authLobby().sendToDefaultLobby(player, pending);
            return;
        }
        plugin.authLobby().sendToAuthLobby(player, pending);
        plugin.prompts().showImmediate(player, pending);
    }

    private void logIdentity(Player player, AuthResult result) {
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        UUID offline = PlayerIdentities.offlineUuid(name);
        plugin.getLogger().info("[identity] player=" + name
                + " serverUuid=" + uuid
                + " usedByPlugin=" + uuid
                + " offlineUuid=" + offline
                + " type=" + (PlayerIdentities.matchesOfflineUuid(uuid, name) ? "CRACKED" : "PREMIUM-OR-FORWARDED")
                + " outcome=" + result.outcome()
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
        plugin.auth().untrack(uuid);
        plugin.prompts().forget(uuid);
        plugin.authLobby().forget(uuid);
    }
}
