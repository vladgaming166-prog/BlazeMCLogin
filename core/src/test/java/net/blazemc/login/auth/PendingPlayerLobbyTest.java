package net.blazemc.login.auth;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PendingPlayerLobbyTest {

    @Test
    void joinLocationIsCapturedOnceAndPostAuthTeleportRunsOnce() {
        PendingPlayer pending = new PendingPlayer(UUID.randomUUID(), "Steve", "hash", "10.0.0.1", 1L);
        pending.captureJoinLocation("survival", 10, 64, 10, 90, 0);
        pending.captureJoinLocation("auth", 1, 80, 1, 0, 0);
        assertThat(pending.joinWorld()).isEqualTo("survival");
        assertThat(pending.joinX()).isEqualTo(10);
        pending.freezeAt("auth", 1, 80, 1, 0, 0);
        assertThat(pending.joinWorld()).isEqualTo("survival");
        assertThat(pending.frozenWorld()).isEqualTo("auth");

        assertThat(pending.markPostAuthTeleported()).isTrue();
        assertThat(pending.markPostAuthTeleported()).isFalse();
        pending.clearAuth();
        assertThat(pending.markPostAuthTeleported()).isTrue();
    }
}
