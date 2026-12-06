package net.blazemc.login.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * Reads and writes {@code auth-lobby.yml}. Commands always rewrite the whole file
 * so values survive restarts without depending on the account database.
 */
public final class AuthLobbyYaml {

    public static final String FILE_NAME = "auth-lobby.yml";

    private AuthLobbyYaml() {
    }

    public static AuthLobbySettings load(Path dataFolder) {
        Map<String, Object> yaml = YamlSupport.load(dataFolder.resolve(FILE_NAME));
        return fromMap(yaml);
    }

    public static AuthLobbySettings fromMap(Map<String, Object> yaml) {
        if (yaml == null || yaml.isEmpty()) {
            return AuthLobbySettings.defaults();
        }
        PositionSettings lobby = position(yaml, "auth-lobby");
        String authWorld = blankToEmpty(YamlSupport.string(yaml, "auth-world.name",
                YamlSupport.string(yaml, "auth-world", "")));
        PositionSettings authSpawn = position(yaml, "auth-world.spawn");
        String defaultWorld = blankToEmpty(YamlSupport.string(yaml, "default-lobby.world",
                YamlSupport.string(yaml, "default-lobby-world", "")));
        PositionSettings defaultSpawn = position(yaml, "default-lobby.spawn");
        return new AuthLobbySettings(lobby, authWorld, authSpawn, defaultWorld, defaultSpawn);
    }

    public static void save(Path dataFolder, AuthLobbySettings settings) throws IOException {
        Files.createDirectories(dataFolder);
        Files.writeString(dataFolder.resolve(FILE_NAME), render(settings), StandardCharsets.UTF_8);
    }

    public static String render(AuthLobbySettings settings) {
        AuthLobbySettings value = settings == null ? AuthLobbySettings.defaults() : settings;
        return """
                # =============================================================================
                # BlazeMCLogin — Auth Lobby
                # Written by /bml setauthlobby, setauthworld, setauthworldspawn,
                # setdefaultlobbyworld and setdefaultlobbyspawn. Do not store secrets here.
                # =============================================================================
                auth-lobby:
                  enabled: %s
                  world: %s
                  world-uid: %s
                  x: %s
                  y: %s
                  z: %s
                  yaw: %s
                  pitch: %s
                auth-world:
                  # Empty = unused. Unauthenticated players then use auth-lobby.world.
                  name: %s
                  spawn:
                    enabled: %s
                    world: %s
                    world-uid: %s
                    x: %s
                    y: %s
                    z: %s
                    yaw: %s
                    pitch: %s
                default-lobby:
                  world: %s
                  spawn:
                    enabled: %s
                    world: %s
                    world-uid: %s
                    x: %s
                    y: %s
                    z: %s
                    yaw: %s
                    pitch: %s
                """.formatted(
                bool(value.authLobby().set()),
                quote(value.authLobby().world()),
                quote(value.authLobby().worldUid()),
                num(value.authLobby().x()),
                num(value.authLobby().y()),
                num(value.authLobby().z()),
                num(value.authLobby().yaw()),
                num(value.authLobby().pitch()),
                quote(value.authWorld()),
                bool(value.authWorldSpawn().set()),
                quote(value.authWorldSpawn().world()),
                quote(value.authWorldSpawn().worldUid()),
                num(value.authWorldSpawn().x()),
                num(value.authWorldSpawn().y()),
                num(value.authWorldSpawn().z()),
                num(value.authWorldSpawn().yaw()),
                num(value.authWorldSpawn().pitch()),
                quote(value.defaultLobbyWorld()),
                bool(value.defaultLobbySpawn().set()),
                quote(value.defaultLobbySpawn().world()),
                quote(value.defaultLobbySpawn().worldUid()),
                num(value.defaultLobbySpawn().x()),
                num(value.defaultLobbySpawn().y()),
                num(value.defaultLobbySpawn().z()),
                num(value.defaultLobbySpawn().yaw()),
                num(value.defaultLobbySpawn().pitch())
        );
    }

    private static PositionSettings position(Map<String, Object> yaml, String prefix) {
        boolean enabled = YamlSupport.bool(yaml, prefix + ".enabled", false);
        String world = blankToEmpty(YamlSupport.string(yaml, prefix + ".world", ""));
        String worldUid = blankToEmpty(YamlSupport.string(yaml, prefix + ".world-uid", ""));
        if (!enabled && world.isEmpty() && worldUid.isEmpty()) {
            return PositionSettings.unset();
        }
        return new PositionSettings(
                enabled || !world.isEmpty() || !worldUid.isEmpty(),
                world,
                worldUid,
                YamlSupport.decimal(yaml, prefix + ".x", 0.5),
                YamlSupport.decimal(yaml, prefix + ".y", 80),
                YamlSupport.decimal(yaml, prefix + ".z", 0.5),
                (float) YamlSupport.decimal(yaml, prefix + ".yaw", 0),
                (float) YamlSupport.decimal(yaml, prefix + ".pitch", 0)
        );
    }

    private static String blankToEmpty(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed) || "''".equals(trimmed) || "\"\"".equals(trimmed)) {
            return "";
        }
        return trimmed;
    }

    private static String quote(String value) {
        String text = value == null ? "" : value;
        return "'" + text.replace("'", "''") + "'";
    }

    private static String bool(boolean value) {
        return value ? "true" : "false";
    }

    private static String num(double value) {
        if (value == Math.rint(value) && !Double.isInfinite(value)) {
            return String.format(Locale.ROOT, "%.1f", value);
        }
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
