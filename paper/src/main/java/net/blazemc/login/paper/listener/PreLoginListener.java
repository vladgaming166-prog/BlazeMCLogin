package net.blazemc.login.paper.listener;

import java.net.InetAddress;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;
import net.blazemc.login.PluginConstants;
import net.blazemc.login.auth.AuthOutcome;
import net.blazemc.login.auth.AuthResult;
import net.blazemc.login.auth.PendingPlayer;
import net.blazemc.login.ip.IpAddressNormalizer;
import net.blazemc.login.message.ColorParser;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.premium.PlayerIdentities;
import net.blazemc.login.storage.PremiumReservationRecord;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

/**
 * Fail-closed identification on the async pre-login thread. Bukkit entity APIs
 * are not used here.
 */
public final class PreLoginListener implements Listener {

    private final BlazeMCLoginPlugin plugin;

    public PreLoginListener(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        if (plugin.readiness() == null || !plugin.readiness().mandatoryReady()) {
            return;
        }
        UUID uuid = event.getUniqueId();
        String name = event.getName();
        InetAddress address = event.getAddress();
        plugin.getLogger().info("[auth] prelogin conn start name=" + name
                + " paperUuid=" + uuid
                + " offlineUuid=" + PlayerIdentities.offlineUuid(name)
                + " autoLogin=" + plugin.settings().premium().autoLoginEnabled()
                + " authLobbyFirst=" + plugin.settings().premium().authLobbyFirst());
        if (plugin.auth() == null || plugin.database() == null || !plugin.database().isOpen()) {
            plugin.getLogger().severe("[auth] prelogin fail-closed database not open name=" + name
                    + " auth=" + (plugin.auth() == null ? "null" : "present")
                    + " database=" + (plugin.database() == null ? "null" : "present")
                    + " open=" + (plugin.database() != null && plugin.database().isOpen()));
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    ColorParser.parse("&cAuthentication is temporarily unavailable. Try again later."));
            return;
        }
        Optional<PremiumReservationRecord> reserved = Optional.empty();
        try {
            reserved = plugin.auth().reservationByUsername(name);
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.SEVERE, "[auth] premium reservation lookup failed name=" + name
                    + " paperUuid=" + uuid
                    + " continuing with account identification original="
                    + net.blazemc.login.storage.JdbcExceptionFormatter.format(ex), ex);
        }
        if (reserved.isPresent() && !reserved.get().premiumUuid().equals(uuid)) {
            plugin.getLogger().info("[auth] reserved-username kick name=" + name
                    + " paperUuid=" + uuid
                    + " reservedUuid=" + reserved.get().premiumUuid());
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    ColorParser.parse(PluginConstants.PREMIUM_USERNAME_KICK));
            return;
        }
        try {
            String ip = address == null ? "0.0.0.0" : IpAddressNormalizer.normalize(address.getHostAddress());
            String ipHash = plugin.ipHasher().hashNormalized(ip);
            plugin.auth().untrack(uuid);
            PendingPlayer pending = plugin.auth().trackJoin(uuid, name, ipHash, ip, System.currentTimeMillis());
            boolean bypass = false;
            AuthResult result = plugin.auth().handleJoin(pending, bypass, System.currentTimeMillis());
            plugin.getLogger().info("[auth] prelogin identified conn=" + pending.connectionId()
                    + " name=" + name
                    + " paperUuid=" + uuid
                    + " state=" + pending.state()
                    + " outcome=" + result.outcome()
                    + " registered=" + pending.registeredAccount()
                    + " existing=" + (result.account() == null ? "none" : result.account().uuid() + "/" + result.account().accountType()));
            if (result.outcome() == AuthOutcome.ACCOUNT_LOCKED) {
                event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                        plugin.messages().component("kick.locked", java.util.Map.of()));
            }
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.SEVERE, "[auth] prelogin account identification failed name=" + name
                    + " paperUuid=" + uuid
                    + " original=" + net.blazemc.login.storage.JdbcExceptionFormatter.format(ex), ex);
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    ColorParser.parse("&cAuthentication is temporarily unavailable. Try again later."));
            plugin.auth().untrack(uuid);
        }
    }
}
