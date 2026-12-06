package net.blazemc.login.paper.listener;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.blazemc.login.auth.AuthOutcome;
import net.blazemc.login.auth.AuthResult;
import net.blazemc.login.auth.PendingPlayer;
import net.blazemc.login.ip.AccountLimitService;
import net.blazemc.login.model.AccountType;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.paper.PaperPlayers;
import net.blazemc.login.premium.PlayerIdentities;
import net.blazemc.login.storage.AccountRecord;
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
        if (plugin.auth().settings().accountLimits().blacklist() != null) {
            AccountLimitService.Decision listed = new AccountLimitService(plugin.accounts(), plugin.ipHasher())
                    .checkNewRegistration(ip, AccountType.UNKNOWN, plugin.settings().accountLimits(), false);
            if (listed == AccountLimitService.Decision.BLACKLISTED) {
                player.kick(plugin.messages().component("kick.blacklisted", Map.of()));
                return;
            }
        }
        String ipHash = plugin.ipHasher().hashNormalized(ip);
        logIdentity(player);
        PendingPlayer pending = plugin.auth().trackJoin(player.getUniqueId(), player.getName(), ipHash, ip, System.currentTimeMillis());
        Location loc = player.getLocation();
        String world = loc.getWorld() == null ? "world" : loc.getWorld().getName();
        pending.captureJoinLocation(world, loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch());
        pending.freezeAt(world, loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch());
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

    private void logIdentity(Player player) {
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        UUID offline = PlayerIdentities.offlineUuid(name);
        Optional<AccountRecord> byUuid = plugin.accounts().findByUuid(uuid);
        Optional<AccountRecord> byName = plugin.accounts().findByUsername(name);
        boolean conflict = byName.isPresent() && !byName.get().uuid().equals(uuid);
        plugin.getLogger().info("[identity] player=" + name
                + " serverUuid=" + uuid
                + " usedByPlugin=" + uuid
                + " offlineUuid=" + offline
                + " type=" + (PlayerIdentities.matchesOfflineUuid(uuid, name) ? "CRACKED" : "PREMIUM-OR-FORWARDED")
                + " existingByUuid=" + byUuid.map(record -> record.uuid() + "/" + record.accountType()).orElse("none")
                + " existingByName=" + byName.map(record -> record.uuid() + "/" + record.accountType()).orElse("none")
                + " conflict=" + conflict);
    }

    private void afterJoin(Player player, PendingPlayer pending, AuthResult result) {
        if (!player.isOnline()) {
            return;
        }
        if (result.outcome() == net.blazemc.login.auth.AuthOutcome.ACCOUNT_LOCKED) {
            player.kick(plugin.messages().component("kick.locked", Map.of()));
            return;
        }
        if (result.authenticates() || pending.authenticated()) {
            plugin.authLobby().sendToDefaultLobby(player, pending);
            return;
        }
        int wait = plugin.settings().premium().autoLoginEnabled()
                ? Math.max(0, plugin.settings().premium().waitForBridgeMillis())
                : 0;
        if (wait <= 0) {
            plugin.authLobby().sendToAuthLobby(player, pending);
            prompt(player, pending);
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (pending.authenticated()) {
                plugin.authLobby().sendToDefaultLobby(player, pending);
                return;
            }
            plugin.authLobby().sendToAuthLobby(player, pending);
            prompt(player, pending);
        }, Math.max(1L, wait / 50L));
    }

    private void prompt(Player player, PendingPlayer pending) {
        if (!player.isOnline() || pending.authenticated()) {
            return;
        }
        boolean registered = plugin.accounts().findByUuid(player.getUniqueId()).isPresent()
                || plugin.accounts().findByUsername(player.getName()).isPresent();
        player.sendMessage(plugin.messages().component(registered ? "login.prompt" : "register.prompt", Map.of()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.auth().untrack(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onKick(PlayerKickEvent event) {
        plugin.auth().untrack(event.getPlayer().getUniqueId());
    }
}
