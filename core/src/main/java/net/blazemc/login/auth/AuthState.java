package net.blazemc.login.auth;

/**
 * Single authoritative authentication phase for one connection.
 * Transitions are validated; stale async callbacks must not move a newer state backwards.
 */
public enum AuthState {
    INITIALIZING,
    IDENTIFYING,
    PREMIUM_VERIFIED,
    REGISTERED_NOT_AUTHENTICATED,
    UNREGISTERED,
    AUTHENTICATED,
    FAILED;

    public boolean restricted() {
        return this != AUTHENTICATED;
    }

    public boolean promptsLogin() {
        return this == REGISTERED_NOT_AUTHENTICATED;
    }

    public boolean promptsRegister() {
        return this == UNREGISTERED;
    }

    public boolean canTransitionTo(AuthState next) {
        if (next == null) {
            return false;
        }
        if (this == next) {
            return true;
        }
        return switch (this) {
            case INITIALIZING -> next == IDENTIFYING
                    || next == UNREGISTERED
                    || next == REGISTERED_NOT_AUTHENTICATED
                    || next == FAILED;
            case IDENTIFYING -> next == PREMIUM_VERIFIED
                    || next == REGISTERED_NOT_AUTHENTICATED
                    || next == UNREGISTERED
                    || next == AUTHENTICATED
                    || next == FAILED;
            case PREMIUM_VERIFIED -> next == AUTHENTICATED
                    || next == UNREGISTERED
                    || next == REGISTERED_NOT_AUTHENTICATED
                    || next == FAILED;
            case REGISTERED_NOT_AUTHENTICATED -> next == AUTHENTICATED
                    || next == PREMIUM_VERIFIED
                    || next == UNREGISTERED
                    || next == FAILED;
            case UNREGISTERED -> next == AUTHENTICATED
                    || next == PREMIUM_VERIFIED
                    || next == REGISTERED_NOT_AUTHENTICATED
                    || next == FAILED;
            case AUTHENTICATED -> next == REGISTERED_NOT_AUTHENTICATED || next == UNREGISTERED;
            case FAILED -> next == FAILED;
        };
    }
}
