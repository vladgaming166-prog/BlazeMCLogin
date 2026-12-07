package net.blazemc.login.paper.command;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import net.blazemc.login.PluginConstants;
import net.blazemc.login.auth.AuthOutcome;
import net.blazemc.login.auth.AuthResult;
import net.blazemc.login.ip.IpAddressNormalizer;
import net.blazemc.login.migrate.LimboAuthMigrator;
import net.blazemc.login.model.LanguageCode;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.storage.AccountRecord;
import net.blazemc.login.storage.SessionRecord;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class AdminCommand implements CommandExecutor, TabCompleter {

    public static final List<String> SUBS = List.of(
            "help", "version", "debug", "readiness", "premiumusers",
            "reload", "status", "info", "accounts", "unregister", "resetpassword",
            "lock", "unlock", "session", "invalidate-session", "backup", "migrate", "language",
            "setauthlobby", "setauthworld", "setauthworldspawn", "setdefaultlobbyworld", "setdefaultlobbyspawn",
            "premiumusersautologin", "premiumauthlobby"
    );

    private final BlazeMCLoginPlugin plugin;

    public AdminCommand(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 0 || "help".equalsIgnoreCase(args[0])) {
            help(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (!hasPermission(sender, sub)) {
            sender.sendMessage(plugin.messages().component("error.no-permission", Map.of()));
            return true;
        }
        switch (sub) {
            case "reload" -> {
                plugin.reloadRuntime(true);
                sender.sendMessage(plugin.messages().component("admin.reload", Map.of()));
            }
            case "status" -> status(sender);
            case "info" -> info(sender, args);
            case "accounts" -> accounts(sender, args);
            case "unregister" -> mutate(sender, args, uuid -> plugin.auth().unregister(uuid), "admin.unregister");
            case "resetpassword" -> mutate(sender, args, uuid -> plugin.auth().resetPassword(uuid), "admin.resetpassword");
            case "lock" -> mutate(sender, args, uuid -> plugin.auth().setLocked(uuid, true), "admin.lock");
            case "unlock" -> mutate(sender, args, uuid -> plugin.auth().setLocked(uuid, false), "admin.unlock");
            case "session" -> session(sender, args);
            case "invalidate-session" -> invalidate(sender, args);
            case "backup" -> backup(sender);
            case "migrate" -> migrate(sender, args);
            case "language" -> language(sender, args);
            case "setauthlobby" -> setAuthLobby(sender);
            case "setauthworld" -> setAuthWorld(sender, args);
            case "setauthworldspawn" -> setAuthWorldSpawn(sender);
            case "setdefaultlobbyworld" -> setDefaultLobbyWorld(sender, args);
            case "setdefaultlobbyspawn" -> setDefaultLobbySpawn(sender);
            case "premiumusersautologin" -> premiumUsersAutoLogin(sender, args);
            case "premiumauthlobby" -> premiumAuthLobby(sender, args);
            case "version" -> version(sender);
            case "debug" -> debug(sender, args);
            case "readiness" -> readiness(sender);
            case "premiumusers" -> premiumUsers(sender);
            default -> sender.sendMessage(plugin.messages().component("admin.unknown", Map.of()));
        }
        return true;
    }

    private boolean hasPermission(CommandSender sender, String sub) {
        if (sender.hasPermission(PluginConstants.PERM_ADMIN)) {
            return true;
        }
        return switch (sub) {
            case "reload", "language" -> sender.hasPermission(PluginConstants.PERM_RELOAD) || sender.hasPermission(PluginConstants.PERM_LANGUAGE);
            case "status", "info" -> sender.hasPermission(PluginConstants.PERM_INFO);
            case "accounts" -> sender.hasPermission(PluginConstants.PERM_ACCOUNTS);
            case "unregister" -> sender.hasPermission(PluginConstants.PERM_UNREGISTER);
            case "resetpassword" -> sender.hasPermission(PluginConstants.PERM_RESETPASSWORD);
            case "lock", "unlock" -> sender.hasPermission(PluginConstants.PERM_LOCK);
            case "session", "invalidate-session" -> sender.hasPermission(PluginConstants.PERM_SESSION);
            case "backup" -> sender.hasPermission(PluginConstants.PERM_BACKUP);
            case "migrate" -> sender.hasPermission(PluginConstants.PERM_MIGRATE);
            case "setauthlobby", "setauthworld", "setauthworldspawn", "setdefaultlobbyworld", "setdefaultlobbyspawn"
                    -> sender.hasPermission(PluginConstants.PERM_LOBBY);
            case "premiumusersautologin", "premiumauthlobby", "premiumusers", "help", "version", "readiness"
                    -> sender.hasPermission(PluginConstants.PERM_ADMIN);
            case "debug" -> sender.hasPermission(PluginConstants.PERM_ADMIN) || sender.hasPermission(PluginConstants.PERM_DEBUG);
            default -> false;
        };
    }

    private void status(CommandSender sender) {
        long authed = plugin.getServer().getOnlinePlayers().stream().filter(p -> plugin.auth().isAuthenticated(p.getUniqueId())).count();
        var lobby = plugin.settings().authLobby();
        sender.sendMessage(plugin.messages().component("admin.status", Map.of(
                "version", PluginConstants.VERSION,
                "authed", String.valueOf(authed),
                "online", String.valueOf(plugin.getServer().getOnlinePlayers().size()),
                "accounts", String.valueOf(plugin.accounts().countAll()),
                "database", plugin.settings().database().type().name(),
                "language", plugin.settings().language().code(),
                "bridge", plugin.premiumSecret().length == 0 ? "unconfigured" : "ready"
        )));
        sender.sendMessage(plugin.messages().component("admin.status-lobby", Map.of(
                "auth-world", lobby.hasAuthWorld() ? lobby.authWorld() : (lobby.authLobby().hasWorld() ? lobby.authLobby().world() : "unset"),
                "default-lobby", lobby.hasDefaultLobbyWorld() ? lobby.defaultLobbyWorld() : "unset"
        )));
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.usage", Map.of()));
            return;
        }
        Optional<AccountRecord> account = plugin.auth().find(args[1]);
        Player online = plugin.getServer().getPlayerExact(args[1]);
        if (account.isEmpty() && online == null) {
            sender.sendMessage(plugin.messages().component("error.player-not-found", Map.of()));
            return;
        }
        if (account.isPresent()) {
            AccountRecord record = account.get();
            sender.sendMessage(plugin.messages().component("admin.info", Map.of(
                    "name", record.username(),
                    "uuid", record.uuid().toString(),
                    "type", record.accountType().name(),
                    "status", record.status().name(),
                    "registered", Instant.ofEpochMilli(record.registeredAt()).toString(),
                    "last-login", Instant.ofEpochMilli(record.lastLoginAt()).toString(),
                    "password-version", String.valueOf(record.passwordVersion())
            )));
            if (online == null) {
                online = plugin.getServer().getPlayer(record.uuid());
            }
        }
        if (online != null) {
            var pending = plugin.auth().pending(online.getUniqueId());
            boolean authed = pending != null && pending.authenticated();
            boolean registered = account.isPresent() || (pending != null && pending.registeredAccount());
            sender.sendMessage(plugin.messages().component("admin.auth-status", Map.of(
                    "online", "yes",
                    "authed", authed ? "yes" : "no",
                    "registered", registered ? "yes" : "no",
                    "source", pending == null || pending.authSource() == null ? "none" : pending.authSource().name(),
                    "world", online.getWorld() == null ? "unknown" : online.getWorld().getName()
            )));
        } else {
            sender.sendMessage(plugin.messages().component("admin.auth-status", Map.of(
                    "online", "no",
                    "authed", "no",
                    "registered", account.isPresent() ? "yes" : "no",
                    "source", "offline",
                    "world", "-"
            )));
        }
    }

    private void accounts(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.usage", Map.of()));
            return;
        }
        try {
            String normalized = IpAddressNormalizer.normalize(args[1]);
            String hash = plugin.ipHasher().hashNormalized(normalized);
            List<AccountRecord> list = plugin.accounts().findByIpHash(hash);
            sender.sendMessage(plugin.messages().component("admin.accounts", Map.of("hash", hash.substring(0, Math.min(12, hash.length())) + "…")));
            if (list.isEmpty()) {
                sender.sendMessage(plugin.messages().component("admin.accounts-empty", Map.of()));
                return;
            }
            for (AccountRecord record : list) {
                sender.sendMessage(plugin.messages().component("admin.accounts-line", Map.of(
                        "name", record.username(),
                        "type", record.accountType().name(),
                        "uuid", record.uuid().toString()
                )));
            }
        } catch (RuntimeException ex) {
            sender.sendMessage(plugin.messages().component("error.invalid-ip", Map.of()));
        }
    }

    private void mutate(CommandSender sender, String[] args, java.util.function.Function<UUID, AuthResult> action, String successKey) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.usage", Map.of()));
            return;
        }
        Optional<AccountRecord> account = plugin.auth().find(args[1]);
        if (account.isEmpty()) {
            sender.sendMessage(plugin.messages().component("error.player-not-found", Map.of()));
            return;
        }
        plugin.workers().database().execute(() -> {
            AuthResult result = action.apply(account.get().uuid());
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (result.outcome() == AuthOutcome.NOT_REGISTERED) {
                    sender.sendMessage(plugin.messages().component("error.player-not-found", Map.of()));
                } else {
                    sender.sendMessage(plugin.messages().component(successKey, Map.of("name", account.get().username())));
                    Player online = Bukkit.getPlayer(account.get().uuid());
                    if (online != null && (successKey.equals("admin.unregister") || successKey.equals("admin.resetpassword") || successKey.equals("admin.lock"))) {
                        online.kick(plugin.messages().component("kick.locked", Map.of()));
                    }
                }
            });
        });
    }

    private void session(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.usage", Map.of()));
            return;
        }
        Optional<AccountRecord> account = plugin.auth().find(args[1]);
        if (account.isEmpty()) {
            sender.sendMessage(plugin.messages().component("error.player-not-found", Map.of()));
            return;
        }
        Optional<SessionRecord> session = plugin.auth().sessions().restore(
                account.get(), account.get().ipHash(), plugin.settings().sessions(), System.currentTimeMillis());
        if (session.isEmpty()) {
            sender.sendMessage(plugin.messages().component("admin.session-none", Map.of("name", account.get().username())));
            return;
        }
        SessionRecord record = session.get();
        sender.sendMessage(plugin.messages().component("admin.session", Map.of(
                "name", account.get().username(),
                "expires", Instant.ofEpochMilli(record.expiresAt()).toString(),
                "ip", record.ipHash() == null ? "-" : record.ipHash().substring(0, 12) + "…",
                "version", String.valueOf(record.passwordVersion())
        )));
    }

    private void invalidate(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.usage", Map.of()));
            return;
        }
        Optional<AccountRecord> account = plugin.auth().find(args[1]);
        if (account.isEmpty()) {
            sender.sendMessage(plugin.messages().component("error.player-not-found", Map.of()));
            return;
        }
        plugin.auth().sessions().invalidate(account.get().uuid());
        sender.sendMessage(plugin.messages().component("admin.invalidate-session", Map.of("name", account.get().username())));
    }

    private void backup(CommandSender sender) {
        plugin.workers().database().execute(() -> {
            try {
                Path file = plugin.backups().backup();
                plugin.getServer().getScheduler().runTask(plugin, () ->
                        sender.sendMessage(plugin.messages().component("admin.backup", Map.of("file", file.getFileName().toString()))));
            } catch (Exception ex) {
                plugin.getLogger().warning("Backup failed");
                plugin.getServer().getScheduler().runTask(plugin, () ->
                        sender.sendMessage(plugin.messages().component("error.database", Map.of())));
            }
        });
    }

    private void migrate(CommandSender sender, String[] args) {
        Path source = args.length >= 2 ? Path.of(args[1]) : plugin.getDataFolder().toPath().getParent().resolve("limboauth").resolve("limboauth.sqlite");
        boolean overwrite = args.length >= 3 && "overwrite".equalsIgnoreCase(args[2]);
        plugin.workers().database().execute(() -> {
            try {
                LimboAuthMigrator.Report report = new LimboAuthMigrator(plugin.accounts(), plugin.backups()).migrate(source, overwrite);
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    sender.sendMessage(plugin.messages().component("admin.migrate", Map.of(
                            "imported", String.valueOf(report.imported()),
                            "duplicates", String.valueOf(report.skippedDuplicate()),
                            "incompatible", String.valueOf(report.skippedIncompatibleHash())
                    )));
                    sender.sendMessage(plugin.messages().componentRaw("&7" + report.notes().stream().findFirst().orElse("")));
                });
            } catch (Exception ex) {
                plugin.getLogger().warning("Migration failed: " + ex.getMessage());
                plugin.getServer().getScheduler().runTask(plugin, () ->
                        sender.sendMessage(plugin.messages().component("error.database", Map.of())));
            }
        });
    }

    private void language(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.language-invalid", Map.of()));
            return;
        }
        LanguageCode code = LanguageCode.parse(args[1]);
        if (!code.code().equals(args[1].trim().toLowerCase(Locale.ROOT))
                && !args[1].equalsIgnoreCase(code.name())
                && !args[1].equalsIgnoreCase("romanian")
                && !args[1].equalsIgnoreCase("english")
                && !args[1].equalsIgnoreCase("romana")) {
            boolean known = Stream.of("ro", "en", "ro-ascii", "romanian", "english", "romana", "roascii")
                    .anyMatch(v -> v.equalsIgnoreCase(args[1]));
            if (!known) {
                sender.sendMessage(plugin.messages().component("admin.language-invalid", Map.of()));
                return;
            }
        }
        if (plugin.setLanguage(code)) {
            sender.sendMessage(plugin.messages().component("admin.language", Map.of("language", code.code() + " (" + code.displayName() + ")")));
        } else {
            sender.sendMessage(plugin.messages().component("error.database", Map.of()));
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return filter(SUBS, args[0]);
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (List.of("info", "unregister", "resetpassword", "lock", "unlock", "session", "invalidate-session", "debug").contains(sub)) {
                return filter(onlineNames(), args[1]);
            }
            if ("language".equals(sub)) {
                return filter(List.of("ro", "en", "ro-ascii"), args[1]);
            }
            if ("setauthworld".equals(sub) || "setdefaultlobbyworld".equals(sub)) {
                return filter(worldNames(), args[1]);
            }
            if ("premiumusersautologin".equals(sub) || "premiumauthlobby".equals(sub)) {
                return filter(List.of("true", "false"), args[1]);
            }
            if ("accounts".equals(sub) || "migrate".equals(sub)) {
                return List.of();
            }
        }
        return List.of();
    }

    public boolean execute(CommandSender sender, String[] args) {
        PluginCommand command = plugin.getCommand("bmlogin");
        if (command == null) {
            help(sender);
            return true;
        }
        return onCommand(sender, command, "bml", args == null ? new String[0] : args);
    }

    private void help(CommandSender sender) {
        sender.sendMessage(plugin.messages().component("admin.help-header", Map.of(
                "version", PluginConstants.VERSION,
                "build", PluginConstants.BUILD_ID
        )));
        sender.sendMessage(plugin.messages().component("admin.help-body", Map.of()));
    }

    private void version(CommandSender sender) {
        sender.sendMessage(plugin.messages().component("admin.version", Map.of(
                "version", PluginConstants.VERSION,
                "build", PluginConstants.BUILD_ID
        )));
    }

    private void debug(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.debug-usage", Map.of()));
            return;
        }
        Player target = plugin.getServer().getPlayerExact(args[1]);
        Optional<AccountRecord> account = plugin.auth().find(args[1]);
        if (target == null && account.isEmpty()) {
            sender.sendMessage(plugin.messages().component("error.player-not-found", Map.of()));
            return;
        }
        var pending = target == null ? null : plugin.auth().pending(target.getUniqueId());
        Map<String, String> debug = new java.util.LinkedHashMap<>();
        debug.put("name", target == null ? account.map(AccountRecord::username).orElse(args[1]) : target.getName());
        debug.put("uuid", target == null ? account.map(a -> a.uuid().toString()).orElse("-") : target.getUniqueId().toString());
        debug.put("state", pending == null ? "none" : pending.state().name());
        debug.put("authed", pending != null && pending.authenticated() ? "yes" : "no");
        debug.put("premium", pending != null && pending.premiumVerified() ? "yes" : "no");
        debug.put("restricted", pending == null || pending.restricted() ? "yes" : "no");
        debug.put("auto-login", String.valueOf(plugin.settings().premium().autoLoginEnabled()));
        debug.put("auth-lobby-first", String.valueOf(plugin.settings().premium().authLobbyFirst()));
        debug.put("identified", pending != null && pending.identifyCompleted() ? "yes" : "no");
        debug.put("world", target == null || target.getWorld() == null ? "-" : target.getWorld().getName());
        debug.put("conn", pending == null ? "-" : pending.connectionId().toString());
        sender.sendMessage(plugin.messages().component("admin.debug", debug));
    }

    private void readiness(CommandSender sender) {
        var state = plugin.readiness();
        if (state == null) {
            sender.sendMessage(plugin.messages().component("admin.readiness", Map.of(
                    "core", "NONE",
                    "database", "NONE",
                    "auth", "NONE",
                    "bridge", "NONE",
                    "mandatory", "false",
                    "finished", "false"
            )));
            return;
        }
        sender.sendMessage(plugin.messages().component("admin.readiness", Map.of(
                "core", state.status(net.blazemc.login.auth.PluginReadiness.Component.CORE).name(),
                "database", state.status(net.blazemc.login.auth.PluginReadiness.Component.DATABASE).name(),
                "auth", state.status(net.blazemc.login.auth.PluginReadiness.Component.AUTH).name(),
                "bridge", state.status(net.blazemc.login.auth.PluginReadiness.Component.PREMIUM_BRIDGE).name(),
                "mandatory", String.valueOf(state.mandatoryReady()),
                "finished", String.valueOf(state.initializationFinished())
        )));
        if (state.failedComponent() != null) {
            sender.sendMessage(plugin.messages().component("admin.readiness-failed", Map.of(
                    "component", state.failedComponent(),
                    "detail", state.failedDetail() == null ? "" : state.failedDetail()
            )));
        }
    }

    private void premiumUsers(CommandSender sender) {
        var list = plugin.auth().listPremiumReservations();
        sender.sendMessage(plugin.messages().component("admin.premium-users-header", Map.of(
                "count", String.valueOf(list.size())
        )));
        if (list.isEmpty()) {
            sender.sendMessage(plugin.messages().component("admin.premium-users-empty", Map.of()));
            return;
        }
        for (var row : list) {
            sender.sendMessage(plugin.messages().component("admin.premium-users-line", Map.of(
                    "name", row.usernameLower(),
                    "uuid", row.premiumUuid().toString()
            )));
        }
    }

    private void premiumUsersAutoLogin(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.premium-auto-login-status", Map.of(
                    "value", String.valueOf(plugin.settings().premium().autoLoginEnabled())
            )));
            return;
        }
        Boolean value = net.blazemc.login.config.BooleanWords.parse(args[1]);
        if (value == null) {
            sender.sendMessage(plugin.messages().component("admin.premium-flag-usage", Map.of(
                    "command", "premiumusersautologin"
            )));
            return;
        }
        if (!plugin.savePremiumFlags(value, plugin.settings().premium().authLobbyFirst())) {
            sender.sendMessage(plugin.messages().component("error.database", Map.of()));
            return;
        }
        sender.sendMessage(plugin.messages().component("admin.premium-auto-login-set", Map.of(
                "value", String.valueOf(value)
        )));
    }

    private void premiumAuthLobby(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.premium-auth-lobby-status", Map.of(
                    "value", String.valueOf(plugin.settings().premium().authLobbyFirst())
            )));
            return;
        }
        Boolean value = net.blazemc.login.config.BooleanWords.parse(args[1]);
        if (value == null) {
            sender.sendMessage(plugin.messages().component("admin.premium-flag-usage", Map.of(
                    "command", "premiumauthlobby"
            )));
            return;
        }
        if (!plugin.savePremiumFlags(plugin.settings().premium().autoLoginEnabled(), value)) {
            sender.sendMessage(plugin.messages().component("error.database", Map.of()));
            return;
        }
        sender.sendMessage(plugin.messages().component("admin.premium-auth-lobby-set", Map.of(
                "value", String.valueOf(value)
        )));
    }

    private void setAuthLobby(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(plugin.messages().component("error.player-only", Map.of()));
            return;
        }
        Location location = player.getLocation();
        if (location.getWorld() == null) {
            sender.sendMessage(plugin.messages().component("admin.lobby-world-missing", Map.of("world", "unknown")));
            return;
        }
        var updated = plugin.settings().authLobby().withAuthLobby(positionOf(location));
        if (!plugin.saveAuthLobby(updated)) {
            sender.sendMessage(plugin.messages().component("error.database", Map.of()));
            return;
        }
        sender.sendMessage(plugin.messages().component("admin.auth-lobby-set", Map.of(
                "world", location.getWorld().getName(),
                "x", format(location.getX()),
                "y", format(location.getY()),
                "z", format(location.getZ())
        )));
    }

    private void setAuthWorld(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.lobby-usage-world", Map.of("command", "setauthworld")));
            return;
        }
        org.bukkit.World world = plugin.getServer().getWorld(args[1]);
        if (world == null) {
            sender.sendMessage(plugin.messages().component("admin.lobby-world-missing", Map.of("world", args[1])));
            return;
        }
        var updated = plugin.settings().authLobby().withAuthWorld(world.getName());
        if (!plugin.saveAuthLobby(updated)) {
            sender.sendMessage(plugin.messages().component("error.database", Map.of()));
            return;
        }
        sender.sendMessage(plugin.messages().component("admin.auth-world-set", Map.of("world", world.getName())));
    }

    private void setAuthWorldSpawn(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(plugin.messages().component("error.player-only", Map.of()));
            return;
        }
        Location location = player.getLocation();
        if (location.getWorld() == null) {
            sender.sendMessage(plugin.messages().component("admin.lobby-world-missing", Map.of("world", "unknown")));
            return;
        }
        var current = plugin.settings().authLobby();
        String authWorld = current.hasAuthWorld() ? current.authWorld() : location.getWorld().getName();
        if (current.hasAuthWorld() && !location.getWorld().getName().equalsIgnoreCase(current.authWorld())) {
            sender.sendMessage(plugin.messages().component("admin.auth-world-spawn-wrong-world", Map.of(
                    "world", current.authWorld(),
                    "current", location.getWorld().getName()
            )));
            return;
        }
        var updated = current.withAuthWorld(authWorld).withAuthWorldSpawn(positionOf(location));
        if (!plugin.saveAuthLobby(updated)) {
            sender.sendMessage(plugin.messages().component("error.database", Map.of()));
            return;
        }
        sender.sendMessage(plugin.messages().component("admin.auth-world-spawn-set", Map.of(
                "world", location.getWorld().getName(),
                "x", format(location.getX()),
                "y", format(location.getY()),
                "z", format(location.getZ())
        )));
    }

    private void setDefaultLobbyWorld(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().component("admin.lobby-usage-world", Map.of("command", "setdefaultlobbyworld")));
            return;
        }
        org.bukkit.World world = plugin.getServer().getWorld(args[1]);
        if (world == null) {
            sender.sendMessage(plugin.messages().component("admin.lobby-world-missing", Map.of("world", args[1])));
            return;
        }
        Location spawn;
        if (sender instanceof Player player && player.getWorld() != null
                && player.getWorld().getName().equalsIgnoreCase(world.getName())) {
            spawn = player.getLocation();
        } else {
            spawn = world.getSpawnLocation();
        }
        var updated = plugin.settings().authLobby().withDefaultLobby(world.getName(), positionOf(spawn));
        if (!plugin.saveAuthLobby(updated)) {
            sender.sendMessage(plugin.messages().component("error.database", Map.of()));
            return;
        }
        sender.sendMessage(plugin.messages().component("admin.default-lobby-set", Map.of(
                "world", world.getName(),
                "x", format(spawn.getX()),
                "y", format(spawn.getY()),
                "z", format(spawn.getZ())
        )));
    }

    private void setDefaultLobbySpawn(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(plugin.messages().component("error.player-only", Map.of()));
            return;
        }
        Location location = player.getLocation();
        if (location.getWorld() == null) {
            sender.sendMessage(plugin.messages().component("admin.lobby-world-missing", Map.of("world", "unknown")));
            return;
        }
        var updated = plugin.settings().authLobby().withDefaultLobbySpawn(positionOf(location));
        if (!plugin.saveAuthLobby(updated)) {
            sender.sendMessage(plugin.messages().component("error.database", Map.of()));
            return;
        }
        sender.sendMessage(plugin.messages().component("admin.default-lobby-spawn-set", Map.of(
                "world", location.getWorld().getName(),
                "x", format(location.getX()),
                "y", format(location.getY()),
                "z", format(location.getZ())
        )));
    }

    private static net.blazemc.login.config.PositionSettings positionOf(Location location) {
        org.bukkit.World world = location.getWorld();
        return net.blazemc.login.config.PositionSettings.of(
                world == null ? "" : world.getName(),
                world == null ? "" : world.getUID().toString(),
                location.getX(), location.getY(), location.getZ(),
                location.getYaw(), location.getPitch()
        );
    }

    private List<String> worldNames() {
        List<String> names = new ArrayList<>();
        for (org.bukkit.World world : plugin.getServer().getWorlds()) {
            names.add(world.getName());
        }
        return names;
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }

    private List<String> onlineNames() {
        List<String> names = new ArrayList<>();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            names.add(player.getName());
        }
        return names;
    }

    private List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(p)) {
                out.add(option);
            }
        }
        return out;
    }
}
