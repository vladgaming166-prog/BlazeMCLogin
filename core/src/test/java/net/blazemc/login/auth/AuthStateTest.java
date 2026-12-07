package net.blazemc.login.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthStateTest {

    @Test
    void onlyAuthenticatedIsUnrestricted() {
        for (AuthState state : AuthState.values()) {
            if (state == AuthState.AUTHENTICATED) {
                assertThat(state.restricted()).isFalse();
            } else {
                assertThat(state.restricted()).isTrue();
            }
        }
    }

    @Test
    void initializingCannotSkipToAuthenticated() {
        assertThat(AuthState.INITIALIZING.canTransitionTo(AuthState.AUTHENTICATED)).isFalse();
        assertThat(AuthState.INITIALIZING.canTransitionTo(AuthState.IDENTIFYING)).isTrue();
        assertThat(AuthState.INITIALIZING.canTransitionTo(AuthState.UNREGISTERED)).isTrue();
        assertThat(AuthState.FAILED.canTransitionTo(AuthState.AUTHENTICATED)).isFalse();
        assertThat(AuthState.FAILED.canTransitionTo(AuthState.UNREGISTERED)).isFalse();
    }

    @Test
    void identifyingCanReachTerminalAuthStates() {
        assertThat(AuthState.IDENTIFYING.canTransitionTo(AuthState.UNREGISTERED)).isTrue();
        assertThat(AuthState.IDENTIFYING.canTransitionTo(AuthState.REGISTERED_NOT_AUTHENTICATED)).isTrue();
        assertThat(AuthState.IDENTIFYING.canTransitionTo(AuthState.PREMIUM_VERIFIED)).isTrue();
        assertThat(AuthState.PREMIUM_VERIFIED.canTransitionTo(AuthState.UNREGISTERED)).isTrue();
        assertThat(AuthState.PREMIUM_VERIFIED.canTransitionTo(AuthState.AUTHENTICATED)).isTrue();
    }
}
