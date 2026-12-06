package net.blazemc.login.config;

/**
 * Persistent Auth Lobby / Auth World / Default Lobby destinations.
 * Optional fields are empty until an admin runs the matching {@code /bml} command.
 */
public record AuthLobbySettings(
        PositionSettings authLobby,
        String authWorld,
        PositionSettings authWorldSpawn,
        String defaultLobbyWorld,
        PositionSettings defaultLobbySpawn
) {
    public static AuthLobbySettings defaults() {
        return new AuthLobbySettings(
                PositionSettings.unset(),
                "",
                PositionSettings.unset(),
                "",
                PositionSettings.unset()
        );
    }

    public boolean hasAuthWorld() {
        return authWorld != null && !authWorld.isBlank();
    }

    public boolean hasDefaultLobbyWorld() {
        return defaultLobbyWorld != null && !defaultLobbyWorld.isBlank();
    }

    public AuthLobbySettings withAuthLobby(PositionSettings position) {
        return new AuthLobbySettings(position, authWorld, authWorldSpawn, defaultLobbyWorld, defaultLobbySpawn);
    }

    public AuthLobbySettings withAuthWorld(String world) {
        String name = world == null ? "" : world.trim();
        return new AuthLobbySettings(authLobby, name, authWorldSpawn, defaultLobbyWorld, defaultLobbySpawn);
    }

    public AuthLobbySettings withAuthWorldSpawn(PositionSettings position) {
        return new AuthLobbySettings(authLobby, authWorld, position, defaultLobbyWorld, defaultLobbySpawn);
    }

    public AuthLobbySettings withDefaultLobby(String world, PositionSettings spawn) {
        String name = world == null ? "" : world.trim();
        return new AuthLobbySettings(authLobby, authWorld, authWorldSpawn, name, spawn);
    }

    public AuthLobbySettings withDefaultLobbySpawn(PositionSettings spawn) {
        String world = spawn != null && spawn.hasWorld() ? spawn.world() : defaultLobbyWorld;
        return new AuthLobbySettings(authLobby, authWorld, authWorldSpawn, world, spawn == null ? PositionSettings.unset() : spawn);
    }
}
