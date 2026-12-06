package net.blazemc.login.config;

/**
 * Chat, action-bar and title reminders shown only to unauthenticated players.
 */
public record PromptSettings(
        boolean chatEnabled,
        int chatIntervalSeconds,
        boolean actionBarEnabled,
        boolean titleEnabled,
        int titleFadeInTicks,
        int titleStayTicks,
        int titleFadeOutTicks,
        int titleRefreshSeconds
) {
    public PromptSettings {
        chatIntervalSeconds = Math.max(1, chatIntervalSeconds);
        titleRefreshSeconds = Math.max(1, titleRefreshSeconds);
        titleFadeInTicks = Math.max(0, titleFadeInTicks);
        titleStayTicks = Math.max(20, titleStayTicks);
        titleFadeOutTicks = Math.max(0, titleFadeOutTicks);
    }

    public static PromptSettings defaults() {
        return new PromptSettings(true, 5, true, true, 10, 70, 10, 4);
    }
}
