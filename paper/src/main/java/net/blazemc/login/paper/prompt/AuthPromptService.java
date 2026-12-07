package net.blazemc.login.paper.prompt;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.blazemc.login.auth.AuthState;
import net.blazemc.login.auth.PendingPlayer;
import net.blazemc.login.config.PromptSettings;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * One global timer for chat, action-bar and title reminders. No per-player tasks.
 */
public final class AuthPromptService {

    private static final long UNKNOWN_PROMPT_AFTER_MILLIS = 1500L;

    private final BlazeMCLoginPlugin plugin;
    private final ConcurrentHashMap<UUID, Long> lastChatMillis = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> lastTitleMillis = new ConcurrentHashMap<>();
    private volatile BukkitTask task;

    public AuthPromptService(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stopTimer();
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void shutdown() {
        stopTimer();
        lastChatMillis.clear();
        lastTitleMillis.clear();
    }

    public void forget(UUID uuid) {
        if (uuid == null) {
            return;
        }
        lastChatMillis.remove(uuid);
        lastTitleMillis.remove(uuid);
    }

    public void showImmediate(Player player, PendingPlayer pending) {
        if (player == null || pending == null || pending.authenticated()) {
            return;
        }
        if (pending.waitingForPremiumVerdict()) {
            return;
        }
        if (!pending.state().promptsLogin() && !pending.state().promptsRegister()) {
            return;
        }
        sendChat(player, pending, true);
        sendActionBar(player, pending);
        sendTitle(player, pending, true);
    }

    public void showPremiumSuccess(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (plugin.settings().premium().successMessage()) {
            player.sendMessage(plugin.messages().component("premium.auto-login", Map.of()));
        }
        PromptSettings prompts = plugin.settings().prompts();
        Title.Times times = Title.Times.times(
                Duration.ofMillis(prompts.titleFadeInTicks() * 50L),
                Duration.ofMillis(prompts.titleStayTicks() * 50L),
                Duration.ofMillis(prompts.titleFadeOutTicks() * 50L)
        );
        player.showTitle(Title.title(
                plugin.messages().colored("premium.title", Map.of()),
                plugin.messages().colored("premium.subtitle", Map.of()),
                times
        ));
    }

    public void onAuthenticated(Player player) {
        if (player == null) {
            return;
        }
        forget(player.getUniqueId());
        player.resetTitle();
        player.sendActionBar(Component.empty());
    }

    private void stopTimer() {
        BukkitTask current = task;
        task = null;
        if (current != null) {
            current.cancel();
        }
    }

    private void tick() {
        if (plugin.auth() == null) {
            return;
        }
        long now = System.currentTimeMillis();
        PromptSettings prompts = plugin.settings().prompts();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            PendingPlayer pending = plugin.auth().pending(player.getUniqueId());
            if (pending == null || pending.authenticated()) {
                continue;
            }
            if (pending.waitingForPremiumVerdict() || pending.state() == AuthState.PREMIUM_VERIFIED) {
                continue;
            }
            if (!pending.state().promptsLogin() && !pending.state().promptsRegister()
                    && pending.state() != AuthState.INITIALIZING
                    && pending.state() != AuthState.IDENTIFYING
                    && pending.state() != AuthState.FAILED) {
                continue;
            }
            if (!pending.accountKnown() && now - pending.joinedAt() < UNKNOWN_PROMPT_AFTER_MILLIS) {
                continue;
            }
            if (prompts.chatEnabled()) {
                Long last = lastChatMillis.get(player.getUniqueId());
                if (last == null || now - last >= prompts.chatIntervalSeconds() * 1000L) {
                    sendChat(player, pending, false);
                }
            }
            if (prompts.actionBarEnabled()) {
                sendActionBar(player, pending);
            }
            if (prompts.titleEnabled()) {
                long refreshMs = Math.max(prompts.titleRefreshSeconds() * 1000L,
                        (prompts.titleStayTicks() + prompts.titleFadeOutTicks()) * 50L);
                Long lastTitle = lastTitleMillis.get(player.getUniqueId());
                if (lastTitle == null || now - lastTitle >= refreshMs) {
                    sendTitle(player, pending, false);
                }
            }
        }
    }

    private void sendChat(Player player, PendingPlayer pending, boolean force) {
        PromptSettings prompts = plugin.settings().prompts();
        if (!prompts.chatEnabled() && !force) {
            return;
        }
        player.sendMessage(plugin.messages().component(chatKey(pending), Map.of()));
        lastChatMillis.put(player.getUniqueId(), System.currentTimeMillis());
    }

    private void sendActionBar(Player player, PendingPlayer pending) {
        if (!plugin.settings().prompts().actionBarEnabled()) {
            return;
        }
        player.sendActionBar(plugin.messages().colored(actionBarKey(pending), Map.of()));
    }

    private void sendTitle(Player player, PendingPlayer pending, boolean force) {
        PromptSettings prompts = plugin.settings().prompts();
        if (!prompts.titleEnabled() && !force) {
            return;
        }
        Title.Times times = Title.Times.times(
                Duration.ofMillis(prompts.titleFadeInTicks() * 50L),
                Duration.ofMillis(prompts.titleStayTicks() * 50L),
                Duration.ofMillis(prompts.titleFadeOutTicks() * 50L)
        );
        player.showTitle(Title.title(
                plugin.messages().colored("auth.title", Map.of()),
                plugin.messages().colored(subtitleKey(pending), Map.of()),
                times
        ));
        lastTitleMillis.put(player.getUniqueId(), System.currentTimeMillis());
    }

    private static String chatKey(PendingPlayer pending) {
        AuthState state = pending.state();
        if (state == AuthState.UNREGISTERED) {
            return "register.prompt";
        }
        if (state == AuthState.REGISTERED_NOT_AUTHENTICATED) {
            return "login.prompt";
        }
        return "auth.prompt.unknown";
    }

    private static String actionBarKey(PendingPlayer pending) {
        AuthState state = pending.state();
        if (state == AuthState.UNREGISTERED) {
            return "register.actionbar";
        }
        if (state == AuthState.REGISTERED_NOT_AUTHENTICATED) {
            return "login.actionbar";
        }
        return "auth.actionbar.unknown";
    }

    private static String subtitleKey(PendingPlayer pending) {
        AuthState state = pending.state();
        if (state == AuthState.UNREGISTERED) {
            return "auth.subtitle.register";
        }
        if (state == AuthState.REGISTERED_NOT_AUTHENTICATED) {
            return "auth.subtitle.login";
        }
        return "auth.subtitle.unknown";
    }
}
