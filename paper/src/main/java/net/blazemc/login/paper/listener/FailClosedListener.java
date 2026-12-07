package net.blazemc.login.paper.listener;

import net.blazemc.login.auth.PluginReadiness;
import net.blazemc.login.message.ColorParser;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Rejects connections only when mandatory CORE/DATABASE/AUTH are not ready.
 * The premium bridge is optional and never blocks cracked authentication.
 * Pre-login may wait out the remaining startup budget on this async thread.
 */
public final class FailClosedListener implements Listener {

    private static final String STARTING = "&cAuthentication is still starting. Try again in a moment.";
    private static final String DATABASE = "&cThe authentication database is unavailable. Contact staff.";
    private static final String UNAVAILABLE = "&cAuthentication is temporarily unavailable. Try again later.";

    private final BlazeMCLoginPlugin plugin;

    public FailClosedListener(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        PluginReadiness readiness = plugin.readiness();
        if (readiness != null && readiness.mandatoryReady()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (readiness != null && (readiness.stillStarting(now) || !readiness.initializationFinished())) {
            long wait = readiness.remainingBudgetMs(now);
            plugin.getLogger().info("[auth] prelogin waiting up to " + wait + "ms for mandatory init name="
                    + event.getName() + " " + readiness.diagnostic());
            if (readiness.awaitMandatory(wait)) {
                plugin.getLogger().info("[auth] prelogin mandatory ready after wait name=" + event.getName());
                return;
            }
        }
        String reason = rejectReason(readiness);
        plugin.getLogger().severe("[auth] fail-closed prelogin name=" + event.getName()
                + " reason=" + reason
                + " kick=" + kickKind(readiness)
                + " " + (readiness == null ? "readiness=null" : readiness.diagnostic())
                + (readiness == null || readiness.failedDetail() == null || readiness.failedDetail().isBlank()
                ? "" : " detail=" + readiness.failedDetail()));
        event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, ColorParser.parse(kickMessage(readiness)));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        PluginReadiness readiness = plugin.readiness();
        if (readiness != null && readiness.mandatoryReady()) {
            return;
        }
        String reason = rejectReason(readiness);
        plugin.getLogger().severe("[auth] fail-closed join name=" + event.getPlayer().getName()
                + " reason=" + reason
                + " kick=" + kickKind(readiness)
                + " " + (readiness == null ? "readiness=null" : readiness.diagnostic())
                + (readiness == null || readiness.failedDetail() == null || readiness.failedDetail().isBlank()
                ? "" : " detail=" + readiness.failedDetail()));
        event.getPlayer().kick(ColorParser.parse(kickMessage(readiness)));
    }

    private static String rejectReason(PluginReadiness readiness) {
        if (readiness == null) {
            return "plugin-not-ready";
        }
        return readiness.failClosedRejectReason();
    }

    private static String kickMessage(PluginReadiness readiness) {
        String kind = kickKind(readiness);
        if ("database".equals(kind)) {
            return DATABASE;
        }
        if ("starting".equals(kind)) {
            return STARTING;
        }
        return UNAVAILABLE;
    }

    static String kickKind(PluginReadiness readiness) {
        if (readiness == null) {
            return "unavailable";
        }
        String reason = readiness.failClosedRejectReason();
        if ("database-unavailable".equals(reason)) {
            return "database";
        }
        if ("startup-timeout".equals(reason)) {
            return "starting";
        }
        return "unavailable";
    }
}
