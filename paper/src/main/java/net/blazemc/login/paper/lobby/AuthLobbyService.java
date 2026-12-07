package net.blazemc.login.paper.lobby;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
 * Main-thread teleports for Auth Lobby and Default Lobby. Missing Auth Lobby
 * worlds are never replaced with the default lobby.
 */
public final class AuthLobbyService {

    private static final int WORLD_RETRY_TICKS = 10;
    private static final int WORLD_RETRY_ATTEMPTS = 12;
    private static final int MISSING_AUTH_WORLD_RETRY_TICKS = 100;

    private final BlazeMCLoginPlugin plugin;
    private final ConcurrentHashMap<UUID, CapturedSpawn> originalSpawns = new ConcurrentHashMap<>();
    private volatile String lastMissingAuthWorldLog;

    public AuthLobbyService(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    public void rememberOriginalSpawn(Player player, Location location) {
        if (player == null || location == null) {
            return;
        }
        rememberOriginalSpawn(player.getUniqueId(), location);
    }

    public void rememberOriginalSpawn(UUID uuid, Location location) {
        if (uuid == null || location == null) {
            return;
        }
        originalSpawns.putIfAbsent(uuid, CapturedSpawn.from(location));
    }

    public CapturedSpawn takeOriginalSpawn(UUID uuid) {
        if (uuid == null) {
            return null;
        }
        return originalSpawns.remove(uuid);
    }

    public void forget(UUID uuid) {
        if (uuid != null) {
            originalSpawns.remove(uuid);
        }
    }

    public Location resolveAuthLobbyLocation() {
        AuthDestination destination = unauthenticatedDestination();
        World world = resolveWorld(destination);
        if (world == null) {
            return null;
        }
        return locationIn(world, destination);
    }

    public AuthDestination unauthenticatedDestination() {
        return AuthLobbyResolver.unauthenticated(plugin.settings().authLobby(), effectiveLoginSpawn());
    }

    public void sendToAuthLobby(Player player, PendingPlayer pending) {
        if (player == null || pending == null || !player.isOnline() || pending.authenticated()) {
            return;
        }
        AuthDestination destination = unauthenticatedDestination();
        if (!destination.present()) {
            logMissingAuthDestination(player);
            freezeInPlace(player, pending);
            return;
        }
        teleport(player, pending, destination, true, 0);
    }

    public void sendToDefaultLobby(Player player, PendingPlayer pending) {
        sendToDefaultLobby(player, pending, 0);
    }

    public void sendToDefaultLobby(Player player, PendingPlayer pending, int delayTicks) {
        if (player == null || pending == null || !player.isOnline() || !pending.authenticated()) {
            return;
        }
        if (!pending.markPostAuthTeleported()) {
            return;
        }
        Runnable send = () -> dispatchDefaultLobby(player, pending);
        if (delayTicks <= 0) {
            send.run();
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, send, delayTicks);
    }

    private void dispatchDefaultLobby(Player player, PendingPlayer pending) {
        if (player == null || pending == null || !player.isOnline() || !pending.authenticated()) {
            return;
        }
        AuthDestination destination = AuthLobbyResolver.postAuth(plugin.settings().authLobby());
        if (!destination.present()) {
            plugin.getLogger().warning("Default Lobby spawn is not configured. Authenticated player "
                    + player.getName() + " will not be moved to a lobby world.");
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

    public boolean isAuthWorld(World world) {
        if (world == null) {
            return false;
        }
        AuthDestination destination = unauthenticatedDestination();
        if (!destination.present()) {
            return false;
        }
        if (destination.worldUid() != null && !destination.worldUid().isBlank()
                && destination.worldUid().equalsIgnoreCase(world.getUID().toString())) {
            return true;
        }
        return destination.world() != null && destination.world().equalsIgnoreCase(world.getName());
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
            if (world == null || isAuthWorld(world)) {
                continue;
            }
            Location spawn = world.getSpawnLocation();
            return AuthDestination.position(
                    world.getName(),
                    world.getUID().toString(),
                    spawn.getX(), spawn.getY(), spawn.getZ(),
                    spawn.getYaw(), spawn.getPitch(),
                    "server-default-spawn"
            );
        }
        return AuthDestination.none();
    }

    private void teleport(Player player, PendingPlayer pending, AuthDestination destination, boolean authLobby, int attempt) {
        if (player == null || !player.isOnline()) {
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
        if (!destination.present()) {
            if (authLobby) {
                logMissingAuthDestination(player);
                freezeInPlace(player, pending);
            }
            return;
        }
        World world = resolveWorld(destination);
        if (world == null) {
            if (authLobby) {
                logMissingAuthWorld(destination);
                freezeInPlace(player, pending);
                plugin.getServer().getScheduler().runTaskLater(plugin,
                        () -> teleport(player, pending, destination, true, attempt + 1),
                        MISSING_AUTH_WORLD_RETRY_TICKS);
                return;
            }
            if (attempt < WORLD_RETRY_ATTEMPTS) {
                plugin.getServer().getScheduler().runTaskLater(plugin,
                        () -> teleport(player, pending, destination, false, attempt + 1),
                        WORLD_RETRY_TICKS);
                return;
            }
            plugin.getLogger().warning("Default lobby world '" + destination.world()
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
            plugin.debug("Teleported " + player.getName() + " to " + destination.kind()
                    + " world=" + world.getName() + " uuid=" + world.getUID());
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Unable to teleport " + player.getName() + " for " + destination.kind(), ex);
        }
    }

    private World resolveWorld(AuthDestination destination) {
        if (destination == null || !destination.present()) {
            return null;
        }
        if (destination.worldUid() != null && !destination.worldUid().isBlank()) {
            try {
                World byUid = plugin.getServer().getWorld(UUID.fromString(destination.worldUid()));
                if (byUid != null) {
                    return byUid;
                }
            } catch (IllegalArgumentException ignored) {
                // fall through to name lookup
            }
        }
        if (destination.world() != null && !destination.world().isBlank()) {
            return plugin.getServer().getWorld(destination.world());
        }
        return null;
    }

    private void freezeInPlace(Player player, PendingPlayer pending) {
        Location current = player.getLocation();
        if (current.getWorld() == null) {
            return;
        }
        pending.freezeAt(current.getWorld().getName(), current.getX(), current.getY(), current.getZ(),
                current.getYaw(), current.getPitch());
    }

    private void logMissingAuthDestination(Player player) {
        String key = "none";
        if (key.equals(lastMissingAuthWorldLog)) {
            return;
        }
        lastMissingAuthWorldLog = key;
        plugin.getLogger().severe("Auth Lobby is not configured. Unauthenticated player "
                + player.getName() + " will stay frozen in place. Use /bml setauthlobby. "
                + "They will NOT be sent to the default lobby.");
    }

    private void logMissingAuthWorld(AuthDestination destination) {
        String key = destination.world() + "|" + destination.worldUid();
        if (key.equals(lastMissingAuthWorldLog)) {
            return;
        }
        lastMissingAuthWorldLog = key;
        plugin.getLogger().severe("Auth Lobby world is not loaded (name='" + destination.world()
                + "', uid='" + destination.worldUid() + "', kind=" + destination.kind()
                + "). Unauthenticated players will stay restricted here and retry. "
                + "They will NOT be sent to the default lobby.");
    }

    private static boolean alreadyAt(Player player, Location location) {
        Location current = player.getLocation();
        if (current.getWorld() == null || location.getWorld() == null) {
            return false;
        }
        if (!current.getWorld().getUID().equals(location.getWorld().getUID())) {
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

    public record CapturedSpawn(String world, String worldUid, double x, double y, double z, float yaw, float pitch) {
        static CapturedSpawn from(Location location) {
            World world = location.getWorld();
            return new CapturedSpawn(
                    world == null ? "" : world.getName(),
                    world == null ? "" : world.getUID().toString(),
                    location.getX(), location.getY(), location.getZ(),
                    location.getYaw(), location.getPitch()
            );
        }
    }
}
