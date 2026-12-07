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

    @Test
    void accountKnownIsIndependentOfAuthentication() {
        PendingPlayer pending = new PendingPlayer(UUID.randomUUID(), "Alex", "hash", "10.0.0.2", 1L);
        assertThat(pending.accountKnown()).isFalse();
        pending.markAccount(false);
        assertThat(pending.accountKnown()).isTrue();
        assertThat(pending.registeredAccount()).isFalse();
        pending.markAccount(true);
        assertThat(pending.registeredAccount()).isTrue();
        assertThat(pending.authenticated()).isFalse();
        assertThat(pending.state()).isEqualTo(AuthState.REGISTERED_NOT_AUTHENTICATED);
        pending.markAccount(false);
        assertThat(pending.state()).isEqualTo(AuthState.UNREGISTERED);
        pending.markAuthenticated(AuthOutcome.LOGGED_IN);
        assertThat(pending.state()).isEqualTo(AuthState.AUTHENTICATED);
    }

    @Test
    void unknownUntilAccountLookupAndPremiumWaitClearsOnAuth() {
        PendingPlayer pending = new PendingPlayer(UUID.randomUUID(), "Alex", "hash", "10.0.0.2", 1L);
        assertThat(pending.state()).isEqualTo(AuthState.INITIALIZING);
        pending.transitionTo(AuthState.IDENTIFYING);
        pending.markWaitingForPremiumVerdict(true);
        assertThat(pending.waitingForPremiumVerdict()).isTrue();
        assertThat(pending.markPromptWaitScheduled()).isTrue();
        assertThat(pending.markPromptWaitScheduled()).isFalse();
        pending.markAuthenticated(AuthOutcome.PREMIUM_AUTO_LOGIN);
        assertThat(pending.waitingForPremiumVerdict()).isFalse();
        assertThat(pending.state()).isEqualTo(AuthState.AUTHENTICATED);
    }

    @Test
    void passwordlessRegisteredAccountIsUnregisteredForPrompts() {
        PendingPlayer pending = new PendingPlayer(UUID.randomUUID(), "Alex", "hash", "10.0.0.2", 1L);
        pending.markAccount(true);
        pending.markPasswordlessAccount(true);
        assertThat(pending.state()).isEqualTo(AuthState.UNREGISTERED);
    }
}
