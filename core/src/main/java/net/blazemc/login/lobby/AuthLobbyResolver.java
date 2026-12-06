package net.blazemc.login.lobby;

import net.blazemc.login.config.AuthLobbySettings;
import net.blazemc.login.config.LoginSpawnSettings;
import net.blazemc.login.config.PositionSettings;

/**
 * Picks Auth Lobby / Default Lobby destinations from saved settings.
 * Does not touch Bukkit worlds — missing worlds are handled by the Paper adapter.
 */
public final class AuthLobbyResolver {

    private AuthLobbyResolver() {
    }

    /**
     * Where an unauthenticated player must wait.
     *
     * <ol>
     *   <li>Auth World + Auth World Spawn, if both are configured</li>
     *   <li>Auth World + Auth Lobby coordinates (rotation preserved)</li>
     *   <li>Auth Lobby saved by {@code /bml setauthlobby}</li>
     *   <li>Legacy {@code login-spawn.yml} if enabled</li>
     * </ol>
     */
    public static AuthDestination unauthenticated(AuthLobbySettings lobby, LoginSpawnSettings legacy) {
        if (lobby == null) {
            lobby = AuthLobbySettings.defaults();
        }
        if (legacy == null) {
            legacy = LoginSpawnSettings.defaults();
        }
        if (lobby.hasAuthWorld() && lobby.authWorldSpawn().set()) {
            PositionSettings spawn = lobby.authWorldSpawn();
            String world = spawn.hasWorld() ? spawn.world() : lobby.authWorld();
            return AuthDestination.position(world, spawn.worldUid(), spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch(), "auth-world-spawn");
        }
        if (lobby.hasAuthWorld() && lobby.authLobby().set()) {
            PositionSettings lobbyPos = lobby.authLobby();
            return AuthDestination.position(
                    lobby.authWorld(),
                    lobbyPos.worldUid(),
                    lobbyPos.x(), lobbyPos.y(), lobbyPos.z(),
                    lobbyPos.yaw(), lobbyPos.pitch(),
                    "auth-lobby-in-auth-world"
            );
        }
        if (lobby.hasAuthWorld()) {
            return AuthDestination.worldOnly(lobby.authWorld(), "", "auth-world");
        }
        if (lobby.authLobby().set()) {
            PositionSettings lobbyPos = lobby.authLobby();
            return AuthDestination.position(
                    lobbyPos.world(),
                    lobbyPos.worldUid(),
                    lobbyPos.x(), lobbyPos.y(), lobbyPos.z(),
                    lobbyPos.yaw(), lobbyPos.pitch(),
                    "auth-lobby"
            );
        }
        if (legacy.enabled() && !isDefaultLobbyWorld(lobby, legacy.world())) {
            return AuthDestination.position(
                    legacy.world(),
                    "",
                    legacy.x(), legacy.y(), legacy.z(),
                    legacy.yaw(), legacy.pitch(),
                    "legacy-login-spawn"
            );
        }
        return AuthDestination.none();
    }

    private static boolean isDefaultLobbyWorld(AuthLobbySettings lobby, String world) {
        if (world == null || world.isBlank()) {
            return false;
        }
        if (lobby.hasDefaultLobbyWorld() && world.equalsIgnoreCase(lobby.defaultLobbyWorld())) {
            return true;
        }
        return lobby.defaultLobbySpawn().set() && world.equalsIgnoreCase(lobby.defaultLobbySpawn().world());
    }

    /**
     * Where a fully authenticated player is sent. Empty means "do not teleport"
     * unless the adapter previously moved them into the Auth Lobby.
     */
    public static AuthDestination postAuth(AuthLobbySettings lobby) {
        if (lobby == null) {
            return AuthDestination.none();
        }
        if (lobby.defaultLobbySpawn().set()) {
            PositionSettings spawn = lobby.defaultLobbySpawn();
            String world = spawn.hasWorld() ? spawn.world() : lobby.defaultLobbyWorld();
            return AuthDestination.position(world, spawn.worldUid(), spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch(), "default-lobby");
        }
        if (lobby.hasDefaultLobbyWorld()) {
            return AuthDestination.worldOnly(lobby.defaultLobbyWorld(), lobby.defaultLobbySpawn().worldUid(), "default-lobby-world");
        }
        return AuthDestination.none();
    }

    public static boolean isAuthWorld(AuthLobbySettings lobby, LoginSpawnSettings legacy, String worldName) {
        if (worldName == null || worldName.isBlank()) {
            return false;
        }
        AuthDestination destination = unauthenticated(lobby, legacy);
        return destination.present() && worldName.equalsIgnoreCase(destination.world());
    }
}
