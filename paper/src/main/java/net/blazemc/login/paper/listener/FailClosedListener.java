package net.blazemc.login.paper.listener;

import net.blazemc.login.message.ColorParser;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Rejects every connection while the plugin is not fully enabled. This must
 * stay registered even if later initialization fails, so the server never
 * silently becomes an open cracked lobby.
 */
public final class FailClosedListener implements Listener {

    private static final String UNAVAILABLE = "&cAuthentication is temporarily unavailable. Try again later.";

    private final BlazeMCLoginPlugin plugin;

    public FailClosedListener(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (plugin.ready()) {
            return;
        }
        plugin.getLogger().severe("[auth] fail-closed prelogin name=" + event.getName()
                + " reason=plugin-not-ready");
        event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, ColorParser.parse(UNAVAILABLE));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.ready()) {
            return;
        }
        event.getPlayer().kick(ColorParser.parse(UNAVAILABLE));
    }
}
