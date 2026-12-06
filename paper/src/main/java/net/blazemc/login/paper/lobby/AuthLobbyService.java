package net.blazemc.login.paper.lobby;

import java.util.logging.Level;
import net.blazemc.login.auth.PendingPlayer;
import net.blazemc.login.config.AuthLobbySettings;
import net.blazemc.login.lobby.AuthDestination;
import net.blazemc.login.lobby.AuthLobbyResolver;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Main-thread teleports for Auth Lobby and Default Lobby. Missing worlds are
 * retried a few times and never throw into the join flow.
 */
public final class AuthLobbyService {

    private static final int WORLD_RETRY_TICKS = 10;
    private static final int WORLD_RETRY_ATTEMPTS = 12;

    private final BlazeMCLoginPlugin plugin;

    public AuthLobbyService(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    public void sendToAuthLobby(Player player, PendingPlayer pending) {
        if (player == null || pending == null || !player.isOnline() || pending.authenticated()) {
            return;
        }
        AuthDestination destination = AuthLobbyResolver.unauthenticated(
                plugin.settings().authLobby(), effectiveLoginSpawn());
        teleport(player, pending, destination, true, 0);
    }

    public void sendToDefaultLobby(Player player, PendingPlayer pending) {
        if (player == null || pending == null || !player.isOnline() || !pending.authenticated()) {
            return;
        }
        if (!pending.markPostAuthTeleported()) {
            return;
        }
        AuthDestination destination = AuthLobbyResolver.postAuth(plugin.settings().authLobby());
        if (!destination.present()) {
            if (pending.sentToAuthLobby()) {
                teleport(player, pending, fallbackAfterAuth(pending), false, 0);
            }
            return;
        }
        teleport(player, pending, destination, false, 0);
    }

    public boolean isAuthWorld(String worldName) {
        return AuthLobbyResolver.isAuthWorld(plugin.settings().authLobby(), effectiveLoginSpawn(), worldName);
    }

    private net.blazemc.login.config.LoginSpawnSettings effectiveLoginSpawn() {
        var spawn = plugin.settings().loginSpawn();
        if (spawn.enabled() || !plugin.settings().restrictions().teleportToLoginSpawn()) {
            return spawn;
        }
        return new net.blazemc.login.config.LoginSpawnSettings(
                true, spawn.world(), spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch());
    }

    private AuthDestination fallbackAfterAuth(PendingPlayer pending) {
        if (pending.hasJoinLocation() && !isAuthWorld(pending.joinWorld())) {
            return AuthDestination.position(
                    pending.joinWorld(),
                    pending.joinX(), pending.joinY(), pending.joinZ(),
                    pending.joinYaw(), pending.joinPitch(),
                    "original-join-location"
            );
        }
        for (World world : plugin.getServer().getWorlds()) {
            if (world == null || isAuthWorld(world.getName())) {
                continue;
            }
            Location spawn = world.getSpawnLocation();
            return AuthDestination.position(
                    world.getName(),
                    spawn.getX(), spawn.getY(), spawn.getZ(),
                    spawn.getYaw(), spawn.getPitch(),
                    "server-default-spawn"
            );
        }
        return AuthDestination.none();
    }

    private void teleport(Player player, PendingPlayer pending, AuthDestination destination, boolean authLobby, int attempt) {
        if (!destination.present() || player == null || !player.isOnline()) {
            return;
        }
        if (!plugin.getServer().isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin,
                    () -> teleport(player, pending, destination, authLobby, attempt));
            return;
        }
        if (authLobby && pending.authenticated()) {
            return;
        }
        if (!authLobby && !pending.authenticated()) {
            return;
        }
        World world = plugin.getServer().getWorld(destination.world());
        if (world == null) {
            if (attempt < WORLD_RETRY_ATTEMPTS) {
                plugin.getServer().getScheduler().runTaskLater(plugin,
                        () -> teleport(player, pending, destination, authLobby, attempt + 1),
                        WORLD_RETRY_TICKS);
                return;
            }
            plugin.getLogger().warning("Auth destination world '" + destination.world()
                    + "' is not loaded. Skipping " + destination.kind() + " teleport for " + player.getName() + ".");
            return;
        }
        Location location = locationIn(world, destination);
        if (alreadyAt(player, location)) {
            if (authLobby) {
                pending.freezeAt(world.getName(), location.getX(), location.getY(), location.getZ(),
                        location.getYaw(), location.getPitch());
                pending.markSentToAuthLobby();
            }
            return;
        }
        try {
            pending.allowNextPluginTeleport();
            if (authLobby) {
                pending.freezeAt(world.getName(), location.getX(), location.getY(), location.getZ(),
                        location.getYaw(), location.getPitch());
                pending.markSentToAuthLobby();
            }
            player.teleport(location);
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Unable to teleport " + player.getName() + " for " + destination.kind(), ex);
        }
    }

    private static boolean alreadyAt(Player player, Location location) {
        Location current = player.getLocation();
        if (current.getWorld() == null || location.getWorld() == null) {
            return false;
        }
        if (!current.getWorld().getName().equalsIgnoreCase(location.getWorld().getName())) {
            return false;
        }
        return current.distanceSquared(location) < 0.25;
    }

    private static Location locationIn(World world, AuthDestination destination) {
        if (!destination.hasCoordinates()) {
            Location spawn = world.getSpawnLocation();
            return new Location(world, spawn.getX(), spawn.getY(), spawn.getZ(), spawn.getYaw(), spawn.getPitch());
        }
        return new Location(world, destination.x(), destination.y(), destination.z(), destination.yaw(), destination.pitch());
    }

    public AuthLobbySettings settings() {
        return plugin.settings().authLobby();
    }
}
