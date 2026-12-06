package net.blazemc.login.premium;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

/**
 * Stable Minecraft identities. Never generates {@link UUID#randomUUID()} for a player.
 *
 * <p>Premium sessions must keep the Mojang/Microsoft UUID. Cracked sessions must keep
 * Velocity's offline UUID {@code OfflinePlayer:&lt;login name&gt;}.</p>
 */
public final class PlayerIdentities {

    private PlayerIdentities() {
    }

    /**
     * Vanilla / Velocity offline-mode UUID for the exact login name (case-sensitive).
     */
    public static UUID offlineUuid(String username) {
        if (username == null) {
            throw new IllegalArgumentException("username");
        }
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
    }

    public static boolean matchesOfflineUuid(UUID uuid, String username) {
        if (uuid == null || username == null || username.isBlank()) {
            return false;
        }
        if (uuid.equals(offlineUuid(username))) {
            return true;
        }
        String lower = username.toLowerCase(Locale.ROOT);
        String upper = username.toUpperCase(Locale.ROOT);
        return uuid.equals(offlineUuid(lower)) || uuid.equals(offlineUuid(upper));
    }

    public static boolean isOfflineStyleUuid(UUID uuid) {
        return uuid != null && uuid.version() == 3;
    }

    /**
     * UUID that must be forwarded to Paper after Velocity has finished the handshake.
     *
     * @param onlineMode        {@code GameProfileRequestEvent.isOnlineMode()} — Mojang session succeeded
     * @param currentUuid       UUID currently on the GameProfile
     * @param originalUuid      UUID on the original profile, if different
     * @param username          login username as Velocity saw it
     * @param knownMojangUuid   Mojang profile UUID if we already looked it up; may be null
     */
    public static UUID resolveForwardedUuid(
            boolean onlineMode,
            UUID currentUuid,
            UUID originalUuid,
            String username,
            UUID knownMojangUuid
    ) {
        if (username == null || username.isBlank()) {
            return currentUuid;
        }
        UUID offline = offlineUuid(username);
        if (onlineMode) {
            if (isUsableOnlineUuid(currentUuid, username, knownMojangUuid)) {
                return currentUuid;
            }
            if (isUsableOnlineUuid(originalUuid, username, knownMojangUuid)) {
                return originalUuid;
            }
            if (knownMojangUuid != null && !matchesOfflineUuid(knownMojangUuid, username)) {
                return knownMojangUuid;
            }
            return currentUuid;
        }
        if (knownMojangUuid != null && currentUuid != null && knownMojangUuid.equals(currentUuid)) {
            return currentUuid;
        }
        if (currentUuid != null && matchesOfflineUuid(currentUuid, username)) {
            return currentUuid;
        }
        return offline;
    }

    public static boolean shouldForceOnlineMode(UUID declaredUuid, String username, UUID knownMojangUuid) {
        if (knownMojangUuid == null) {
            return false;
        }
        if (declaredUuid != null && matchesOfflineUuid(declaredUuid, username)) {
            return false;
        }
        return true;
    }

    private static boolean isUsableOnlineUuid(UUID uuid, String username, UUID knownMojangUuid) {
        if (uuid == null) {
            return false;
        }
        if (matchesOfflineUuid(uuid, username)) {
            return false;
        }
        return knownMojangUuid == null || knownMojangUuid.equals(uuid);
    }

    public static UUID parseMojangHex(String hex) {
        if (hex == null) {
            return null;
        }
        String compact = hex.trim().replace("-", "");
        if (compact.length() != 32 || !compact.matches("[0-9a-fA-F]{32}")) {
            return null;
        }
        String dashed = compact.substring(0, 8) + "-"
                + compact.substring(8, 12) + "-"
                + compact.substring(12, 16) + "-"
                + compact.substring(16, 20) + "-"
                + compact.substring(20, 32);
        try {
            return UUID.fromString(dashed);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
