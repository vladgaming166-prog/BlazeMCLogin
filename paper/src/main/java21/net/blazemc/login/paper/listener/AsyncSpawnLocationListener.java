package net.blazemc.login.paper.listener;

import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import java.util.UUID;
import net.blazemc.login.auth.PendingPlayer;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.paper.auth.PremiumJoinPolicy;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.profile.PlayerProfile;

/**
 * Paper 26 spawn selection happens in the configuration phase, before a player
 * entity exists. This is the supported replacement for PlayerSpawnLocationEvent.
 */
public final class AsyncSpawnLocationListener implements Listener {

    private final BlazeMCLoginPlugin plugin;

    public AsyncSpawnLocationListener(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAsyncSpawn(AsyncPlayerSpawnLocationEvent event) {
        PlayerConfigurationConnection connection = event.getConnection();
        PlayerProfile profile = connection.getProfile();
        UUID uuid = profile.getUniqueId();
        String name = profile.getName();
        Location original = event.getSpawnLocation();
        if (uuid != null && original != null) {
            plugin.authLobby().rememberOriginalSpawn(uuid, original);
        }
        PendingPlayer pending = uuid == null ? null : plugin.auth().pending(uuid);
        if (pending != null && pending.authenticated()) {
            return;
        }
        boolean skipAuth = uuid != null && name != null
                && !PremiumJoinPolicy.rewriteSpawnToAuthLobby(plugin, uuid, name);
        if (skipAuth) {
            plugin.debug("Skipping Auth Lobby first spawn for " + name + " (premium.auth-lobby-first=false)");
            return;
        }
        Location auth = plugin.authLobby().resolveAuthLobbyLocation();
        if (auth == null) {
            plugin.getLogger().severe("Auth Lobby destination is missing or its world is not loaded. "
                    + name + " will not be moved to the default lobby. Configure /bml setauthlobby.");
            return;
        }
        event.setSpawnLocation(auth);
        plugin.debug("Set Paper 26 configuration spawn for " + name + " to Auth Lobby "
                + auth.getWorld().getName() + " " + auth.getX() + "," + auth.getY() + "," + auth.getZ());
    }
}
