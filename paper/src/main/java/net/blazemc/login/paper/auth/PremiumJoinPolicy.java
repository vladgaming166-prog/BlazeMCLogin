package net.blazemc.login.paper.auth;

import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.premium.PlayerIdentities;
import org.bukkit.entity.Player;

/**
 * Decides Auth Lobby vs Default Lobby routing for likely premium identities.
 * Final premium status still comes only from the signed Velocity HMAC.
 */
public final class PremiumJoinPolicy {

    private PremiumJoinPolicy() {
    }

    public static boolean likelyPremiumIdentity(Player player) {
        return player != null && !PlayerIdentities.matchesOfflineUuid(player.getUniqueId(), player.getName());
    }

    public static boolean shouldWaitForBridge(BlazeMCLoginPlugin plugin, Player player) {
        return plugin.settings().premium().autoLoginEnabled()
                && plugin.settings().premium().bridgeEnabled()
                && likelyPremiumIdentity(player);
    }

    public static boolean rewriteSpawnToAuthLobby(BlazeMCLoginPlugin plugin, Player player) {
        return player != null && rewriteSpawnToAuthLobby(plugin, player.getUniqueId(), player.getName());
    }

    public static boolean rewriteSpawnToAuthLobby(BlazeMCLoginPlugin plugin, java.util.UUID uuid, String name) {
        if (!plugin.settings().premium().autoLoginEnabled()) {
            return true;
        }
        if (plugin.settings().premium().authLobbyFirst()) {
            return true;
        }
        return PlayerIdentities.matchesOfflineUuid(uuid, name);
    }

    public static int premiumLobbyDelayTicks(BlazeMCLoginPlugin plugin) {
        return plugin.settings().premium().authLobbyFirst() ? 20 : 0;
    }
}
