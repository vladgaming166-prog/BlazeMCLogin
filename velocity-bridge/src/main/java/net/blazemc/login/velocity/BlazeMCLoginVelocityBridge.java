package net.blazemc.login.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.player.GameProfileRequestEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Dependency;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.util.GameProfile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.blazemc.login.PluginConstants;
import net.blazemc.login.config.YamlSupport;
import net.blazemc.login.premium.MinecraftProfileLookup;
import net.blazemc.login.premium.MojangProfileClient;
import net.blazemc.login.premium.PlayerIdentities;
import net.blazemc.login.premium.PremiumVerification;
import net.blazemc.login.premium.PremiumVerificationCodec;
import net.blazemc.login.premium.PremiumVerifier;
import net.blazemc.login.security.SecureTokens;

@Plugin(
        id = "blazemclogin-bridge",
        name = "BlazeMCLogin Velocity Bridge",
        version = "1.1.2",
        authors = {"BlazeMC Network"},
        description = "HMAC Premium verification that preserves Mojang and offline UUIDs",
        dependencies = {
                @Dependency(id = "blazemc-connection-detector", optional = true)
        }
)
public final class BlazeMCLoginVelocityBridge {

    public static final MinecraftChannelIdentifier CHANNEL =
            MinecraftChannelIdentifier.from(PluginConstants.CHANNEL_ID);

    private final ProxyServer proxy;
    private final Path dataDirectory;
    private final org.slf4j.Logger logger;
    private final MinecraftProfileLookup profiles;
    private final ConcurrentHashMap<String, UUID> mojangUuids = new ConcurrentHashMap<>();
    private byte[] secret = new byte[0];
    private boolean enabled = true;
    private boolean sendOnlyOnlineMode = true;

    @Inject
    public BlazeMCLoginVelocityBridge(ProxyServer proxy, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.dataDirectory = dataDirectory;
        this.logger = org.slf4j.LoggerFactory.getLogger("blazemclogin-bridge");
        this.profiles = new MojangProfileClient();
    }

    BlazeMCLoginVelocityBridge(ProxyServer proxy, Path dataDirectory, MinecraftProfileLookup profiles) {
        this.proxy = proxy;
        this.dataDirectory = dataDirectory;
        this.logger = org.slf4j.LoggerFactory.getLogger("blazemclogin-bridge");
        this.profiles = profiles;
    }

    @Subscribe
    public void onProxyInit(ProxyInitializeEvent event) {
        loadConfig();
        proxy.getChannelRegistrar().register(CHANNEL);
        logger.info("BlazeMCLogin Velocity Bridge {} enabled. Connection Detector: {}. UUID forwarding: preserve Mojang UUID for online-mode sessions, stable OfflinePlayer UUID for cracked sessions.",
                PluginConstants.VERSION,
                connectionDetectorPresent() ? "detected" : "not loaded");
        if (secret.length == 0) {
            logger.warn("Shared HMAC secret is empty. Premium auto-login packets will not be sent. Copy the generated secret from config.yml into Paper premium.yml.");
        }
    }

    @Subscribe
    public EventTask onPreLogin(PreLoginEvent event) {
        if (!event.getResult().isAllowed()) {
            return null;
        }
        String username = event.getUsername();
        UUID declared = declaredUuid(event);
        return EventTask.async(() -> {
            MinecraftProfileLookup.LookupResult lookup = profiles.lookup(username);
            if (lookup.premium() && lookup.premiumUuid() != null) {
                mojangUuids.put(username.toLowerCase(java.util.Locale.ROOT), lookup.premiumUuid());
            }
            boolean forceOnline = lookup.premium()
                    && PlayerIdentities.shouldForceOnlineMode(declared, username, lookup.premiumUuid());
            logger.info("[identity] prelogin player={} declaredUuid={} offlineUuid={} mojangUuid={} lookup={} forceOnlineMode={} detector={}",
                    username,
                    declared,
                    PlayerIdentities.offlineUuid(username),
                    lookup.premiumUuid(),
                    lookup.status(),
                    forceOnline,
                    connectionDetectorPresent());
            if (forceOnline) {
                event.setResult(PreLoginEvent.PreLoginComponentResult.forceOnlineMode());
            }
        });
    }

    @Subscribe(order = PostOrder.LAST)
    public void onGameProfile(GameProfileRequestEvent event) {
        String username = event.getUsername();
        GameProfile profile = event.getGameProfile();
        UUID current = profile == null ? null : profile.getId();
        UUID original = event.getOriginalProfile() == null ? null : event.getOriginalProfile().getId();
        UUID knownMojang = mojangUuids.get(username.toLowerCase(java.util.Locale.ROOT));
        UUID forwarded = PlayerIdentities.resolveForwardedUuid(
                event.isOnlineMode(), current, original, username, knownMojang);
        if (forwarded != null && current != null && !forwarded.equals(current)) {
            event.setGameProfile(profile.withId(forwarded));
            logger.warn("[identity] corrected GameProfile player={} onlineMode={} from={} to={} type={} reason={}",
                    username,
                    event.isOnlineMode(),
                    current,
                    forwarded,
                    event.isOnlineMode() ? "PREMIUM" : "CRACKED",
                    event.isOnlineMode()
                            ? "online-mode session must keep the Mojang UUID"
                            : "cracked session must keep the stable OfflinePlayer UUID");
            return;
        }
        logger.info("[identity] gameprofile player={} uuid={} onlineMode={} type={} source=velocity",
                username,
                forwarded == null ? current : forwarded,
                event.isOnlineMode(),
                event.isOnlineMode() ? "PREMIUM" : "CRACKED");
    }

    @Subscribe
    public void onServerConnected(ServerConnectedEvent event) {
        if (!enabled || secret.length == 0) {
            return;
        }
        Player player = event.getPlayer();
        boolean premium = player.isOnlineMode();
        if (sendOnlyOnlineMode && !premium) {
            return;
        }
        Optional<ServerConnection> connection = player.getCurrentServer();
        if (connection.isEmpty()) {
            return;
        }
        logger.info("[identity] backend player={} uuid={} type={} usedByBridge={} detector={}",
                player.getUsername(),
                player.getUniqueId(),
                premium ? "PREMIUM" : "CRACKED",
                player.getUniqueId(),
                detectorVersion());
        PremiumVerification verification = PremiumVerificationCodec.create(
                player.getUniqueId(),
                player.getUsername(),
                premium,
                detectorVersion()
        );
        byte[] packet = PremiumVerificationCodec.encode(verification, secret);
        boolean sent = connection.get().sendPluginMessage(CHANNEL, packet);
        if (!sent) {
            logger.debug("Backend did not accept premium verification channel for {}", player.getUsername());
        }
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        mojangUuids.remove(event.getPlayer().getUsername().toLowerCase(java.util.Locale.ROOT));
    }

    private static UUID declaredUuid(PreLoginEvent event) {
        try {
            return event.getUniqueId();
        } catch (NoSuchMethodError ignored) {
            return null;
        }
    }

    private String detectorVersion() {
        return proxy.getPluginManager().getPlugin("blazemc-connection-detector")
                .map(PluginContainer::getDescription)
                .flatMap(desc -> desc.getVersion())
                .orElse("none");
    }

    private boolean connectionDetectorPresent() {
        return proxy.getPluginManager().getPlugin("blazemc-connection-detector").isPresent();
    }

    private void loadConfig() {
        try {
            Files.createDirectories(dataDirectory);
            Path file = dataDirectory.resolve("config.yml");
            if (!Files.exists(file)) {
                Files.writeString(file, defaultConfig(""), StandardCharsets.UTF_8);
            }
            Map<String, Object> yaml = YamlSupport.load(file);
            this.enabled = YamlSupport.bool(yaml, "bridge.enabled", true);
            this.sendOnlyOnlineMode = YamlSupport.bool(yaml, "bridge.send-only-when-online-mode", true);
            String secretHex = YamlSupport.string(yaml, "bridge.shared-secret", "");
            if (secretHex == null || secretHex.isBlank() || "CHANGE_ME".equalsIgnoreCase(secretHex)) {
                secretHex = SecureTokens.randomSecret();
                Files.writeString(file, defaultConfig(secretHex), StandardCharsets.UTF_8);
                logger.info("Generated a new HMAC shared secret in config.yml. Copy it to Paper plugins/BlazeMCLogin/premium.yml. The value is not logged.");
            }
            this.secret = PremiumVerifier.parseSecret(secretHex);
        } catch (IOException ex) {
            logger.error("Unable to load BlazeMCLogin bridge config", ex);
        }
    }

    private String defaultConfig(String secret) {
        return """
                # BlazeMCLogin Velocity Bridge
                # Copy shared-secret to Paper: plugins/BlazeMCLogin/premium.yml -> premium.bridge.shared-secret
                # Never commit or log this value.
                #
                # This adapter does not rewrite Velocity online-mode, forwarding mode, or the
                # forwarding secret. For premium names it asks Velocity to verify that one
                # connection (forceOnlineMode) so Paper receives the Mojang UUID. Cracked
                # connections keep the stable OfflinePlayer UUID. Random client LoginStart
                # UUIDs are never used as a permanent identity.
                bridge:
                  enabled: true
                  channel: blazemclogin:v1
                  send-only-when-online-mode: true
                  shared-secret: %s
                """.formatted(secret);
    }
}
