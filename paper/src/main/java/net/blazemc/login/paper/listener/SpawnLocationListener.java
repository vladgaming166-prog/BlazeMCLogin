package net.blazemc.login.paper.listener;

import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.paper.auth.PremiumJoinPolicy;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.spigotmc.event.player.PlayerSpawnLocationEvent;

/**
 * Rewrites the player's first spawn to the Auth Lobby before the client loads
 * the previous logout / default-world location.
 */
public final class SpawnLocationListener implements Listener {

    private final BlazeMCLoginPlugin plugin;

    public SpawnLocationListener(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    @SuppressWarnings("removal")
    public void onSpawnLocation(PlayerSpawnLocationEvent event) {
        Player player = event.getPlayer();
        Location original = event.getSpawnLocation();
        if (original != null) {
            plugin.authLobby().rememberOriginalSpawn(player, original);
        }
        if (!PremiumJoinPolicy.rewriteSpawnToAuthLobby(plugin, player)) {
            plugin.debug("Skipping Auth Lobby first spawn for likely premium identity "
                    + player.getName() + " (premium.auth-lobby-first=false)");
            return;
        }
        Location auth = plugin.authLobby().resolveAuthLobbyLocation();
        if (auth == null) {
            plugin.getLogger().severe("Auth Lobby destination is missing or its world is not loaded. "
                    + player.getName() + " will not be moved to the default lobby. Configure /bml setauthlobby.");
            return;
        }
        event.setSpawnLocation(auth);
        plugin.debug("Set first spawn for " + player.getName() + " to Auth Lobby "
                + auth.getWorld().getName() + " " + auth.getX() + "," + auth.getY() + "," + auth.getZ());
    }
}
