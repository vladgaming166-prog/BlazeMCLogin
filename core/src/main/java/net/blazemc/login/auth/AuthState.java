package net.blazemc.login.auth;

/**
 * Join-time authentication phase. Players must not remain {@link #UNKNOWN}
 * after the account lookup (or a short failure timeout) completes.
 */
public enum AuthState {
    UNKNOWN,
    UNREGISTERED,
    REGISTERED_NOT_AUTHENTICATED,
    AUTHENTICATED,
    PREMIUM_VERIFIED
}
