package net.blazemc.login.lobby;

import net.blazemc.login.config.AuthLobbySettings;
import net.blazemc.login.config.AuthLobbyYaml;
import net.blazemc.login.config.LoginSpawnSettings;
import net.blazemc.login.config.PositionSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AuthLobbyResolverTest {

    @TempDir
    Path temp;

    @Test
    void authWorldSpawnWinsOverAuthLobby() {
        AuthLobbySettings settings = AuthLobbySettings.defaults()
                .withAuthLobby(PositionSettings.of("lobby", 1, 2, 3, 10, 5))
                .withAuthWorld("auth")
                .withAuthWorldSpawn(PositionSettings.of("auth", 10, 64, 10, 90, 0));
        AuthDestination destination = AuthLobbyResolver.unauthenticated(settings, LoginSpawnSettings.defaults());
        assertThat(destination.kind()).isEqualTo("auth-world-spawn");
        assertThat(destination.world()).isEqualTo("auth");
        assertThat(destination.x()).isEqualTo(10);
        assertThat(destination.yaw()).isEqualTo(90f);
    }

    @Test
    void authWorldUsesLobbyCoordinatesWhenSpawnMissing() {
        AuthLobbySettings settings = AuthLobbySettings.defaults()
                .withAuthLobby(PositionSettings.of("world", 8, 80, 8, 45, -10))
                .withAuthWorld("limbo");
        AuthDestination destination = AuthLobbyResolver.unauthenticated(settings, LoginSpawnSettings.defaults());
        assertThat(destination.kind()).isEqualTo("auth-lobby-in-auth-world");
        assertThat(destination.world()).isEqualTo("limbo");
        assertThat(destination.x()).isEqualTo(8);
        assertThat(destination.pitch()).isEqualTo(-10f);
    }

    @Test
    void authLobbyIsUsedWhenAuthWorldNotConfigured() {
        AuthLobbySettings settings = AuthLobbySettings.defaults()
                .withAuthLobby(PositionSettings.of("hub", 0.5, 70, 0.5, 180, 0));
        AuthDestination destination = AuthLobbyResolver.unauthenticated(settings, new LoginSpawnSettings(true, "legacy", 1, 1, 1, 0, 0));
        assertThat(destination.kind()).isEqualTo("auth-lobby");
        assertThat(destination.world()).isEqualTo("hub");
        assertThat(destination.y()).isEqualTo(70);
    }

    @Test
    void legacyLoginSpawnIsFallback() {
        AuthDestination destination = AuthLobbyResolver.unauthenticated(
                AuthLobbySettings.defaults(),
                new LoginSpawnSettings(true, "spawn", 3, 64, 3, 0, 0)
        );
        assertThat(destination.kind()).isEqualTo("legacy-login-spawn");
        assertThat(destination.world()).isEqualTo("spawn");
    }

    @Test
    void authWorldWithoutCoordinatesUsesThatWorld() {
        AuthLobbySettings settings = AuthLobbySettings.defaults().withAuthWorld("limbo");
        AuthDestination destination = AuthLobbyResolver.unauthenticated(settings, LoginSpawnSettings.defaults());
        assertThat(destination.kind()).isEqualTo("auth-world");
        assertThat(destination.world()).isEqualTo("limbo");
        assertThat(destination.hasCoordinates()).isFalse();
    }

    @Test
    void missingWorldSettingsDoNotTeleport() {
        assertThat(AuthLobbyResolver.unauthenticated(AuthLobbySettings.defaults(), LoginSpawnSettings.defaults()).present()).isFalse();
        assertThat(AuthLobbyResolver.postAuth(AuthLobbySettings.defaults()).present()).isFalse();
        assertThat(AuthDestination.position("", 1, 2, 3, 0, 0, "blank").present()).isFalse();
    }

    @Test
    void postAuthUsesDefaultLobbySpawn() {
        AuthLobbySettings settings = AuthLobbySettings.defaults()
                .withDefaultLobby("lobby", PositionSettings.of("lobby", 100, 65, 100, 270, 0));
        AuthDestination destination = AuthLobbyResolver.postAuth(settings);
        assertThat(destination.kind()).isEqualTo("default-lobby");
        assertThat(destination.world()).isEqualTo("lobby");
        assertThat(destination.x()).isEqualTo(100);
    }

    @Test
    void postAuthFallsBackToDefaultLobbyWorldSpawn() {
        AuthLobbySettings settings = AuthLobbySettings.defaults().withDefaultLobby("hub", PositionSettings.unset());
        AuthDestination destination = AuthLobbyResolver.postAuth(settings);
        assertThat(destination.kind()).isEqualTo("default-lobby-world");
        assertThat(destination.world()).isEqualTo("hub");
        assertThat(destination.hasCoordinates()).isFalse();
    }

    @Test
    void postAuthNeverReturnsAuthLobby() {
        AuthLobbySettings settings = AuthLobbySettings.defaults()
                .withAuthLobby(PositionSettings.of("auth", 1, 80, 1, 0, 0))
                .withAuthWorld("auth");
        AuthDestination destination = AuthLobbyResolver.postAuth(settings);
        assertThat(destination.present()).isFalse();
        assertThat(destination.kind()).isNotEqualTo("auth-lobby");
    }

    @Test
    void missingYamlFileLoadsDefaults() {
        AuthLobbySettings loaded = AuthLobbyYaml.load(temp);
        assertThat(loaded.hasAuthWorld()).isFalse();
        assertThat(loaded.authLobby().set()).isFalse();
        assertThat(loaded.hasDefaultLobbyWorld()).isFalse();
    }

    @Test
    void updatingAuthLobbyDoesNotOverwriteDefaultLobby() {
        AuthLobbySettings original = AuthLobbySettings.defaults()
                .withDefaultLobby("hub", PositionSettings.of("hub", 10, 64, 10, 0, 0));
        AuthLobbySettings updated = original.withAuthLobby(PositionSettings.of("auth", 1, 80, 1, 90, 0));
        assertThat(updated.defaultLobbyWorld()).isEqualTo("hub");
        assertThat(updated.defaultLobbySpawn().x()).isEqualTo(10);
        assertThat(updated.authLobby().world()).isEqualTo("auth");
    }

    @Test
    void unauthenticatedNeverUsesDefaultLobbyAsFallback() {
        AuthLobbySettings settings = AuthLobbySettings.defaults()
                .withDefaultLobby("lobby", PositionSettings.of("lobby", 0, 64, 0, 0, 0));
        AuthDestination destination = AuthLobbyResolver.unauthenticated(
                settings, new LoginSpawnSettings(true, "lobby", 1, 2, 3, 0, 0));
        assertThat(destination.present()).isFalse();
        assertThat(destination.kind()).isNotEqualTo("default-lobby");
        assertThat(destination.kind()).isNotEqualTo("legacy-login-spawn");
    }

    @Test
    void yamlRoundTripKeepsWorldUid() throws Exception {
        AuthLobbySettings original = AuthLobbySettings.defaults()
                .withAuthLobby(PositionSettings.of("auth", "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", 1, 80, 1, 0, 0));
        AuthLobbyYaml.save(temp, original);
        AuthLobbySettings loaded = AuthLobbyYaml.load(temp);
        assertThat(loaded.authLobby().worldUid()).isEqualTo("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        assertThat(loaded.authLobby().world()).isEqualTo("auth");
    }

    @Test
    void yamlRoundTripKeepsPositions() throws Exception {
        AuthLobbySettings original = AuthLobbySettings.defaults()
                .withAuthLobby(PositionSettings.of("auth", 1.5, 80, 2.25, 12.5f, -3f))
                .withAuthWorld("auth")
                .withAuthWorldSpawn(PositionSettings.of("auth", 4, 70, 4, 0, 0))
                .withDefaultLobby("world", PositionSettings.of("world", -20, 64, 8, 90, 5));
        AuthLobbyYaml.save(temp, original);
        AuthLobbySettings loaded = AuthLobbyYaml.load(temp);
        assertThat(loaded.authLobby().set()).isTrue();
        assertThat(loaded.authLobby().world()).isEqualTo("auth");
        assertThat(loaded.authLobby().x()).isEqualTo(1.5);
        assertThat(loaded.authWorld()).isEqualTo("auth");
        assertThat(loaded.authWorldSpawn().z()).isEqualTo(4);
        assertThat(loaded.defaultLobbyWorld()).isEqualTo("world");
        assertThat(loaded.defaultLobbySpawn().yaw()).isEqualTo(90f);
        assertThat(AuthLobbyResolver.isAuthWorld(loaded, LoginSpawnSettings.defaults(), "auth")).isTrue();
        assertThat(AuthLobbyResolver.isAuthWorld(loaded, LoginSpawnSettings.defaults(), "world")).isFalse();
    }
}
