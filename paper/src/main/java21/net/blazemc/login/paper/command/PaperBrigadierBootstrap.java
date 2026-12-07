package net.blazemc.login.paper.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.blazemc.login.PluginConstants;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Registers executable Brigadier nodes for {@code /login}, {@code /register}
 * and the full {@code /bml} tree. Argument nodes without {@code executes()}
 * make Paper 26 report "Command incomplete".
 */
public final class PaperBrigadierBootstrap {

    private PaperBrigadierBootstrap() {
    }

    public static void install(BlazeMCLoginPlugin plugin) {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            Commands commands = event.registrar();
            commands.register(
                    plugin.getPluginMeta(),
                    Commands.literal("login")
                            .executes(ctx -> runLogin(plugin, ctx, true))
                            .then(Commands.argument("password", StringArgumentType.greedyString())
                                    .executes(ctx -> runLogin(plugin, ctx, false)))
                            .build(),
                    "Authenticate with your password",
                    List.of("l", "log")
            );
            commands.register(
                    plugin.getPluginMeta(),
                    Commands.literal("register")
                            .executes(ctx -> runRegister(plugin, ctx, true))
                            .then(Commands.argument("password", StringArgumentType.word())
                                    .then(Commands.argument("confirm_password", StringArgumentType.word())
                                            .executes(ctx -> runRegister(plugin, ctx, false))))
                            .build(),
                    "Register a new account",
                    List.of("reg")
            );
            LiteralCommandNode<CommandSourceStack> admin = adminTree(plugin, "bmlogin");
            commands.register(plugin.getPluginMeta(), admin, "BlazeMCLogin administration", List.of("bml", "blazemclogin"));
        });
    }

    private static LiteralCommandNode<CommandSourceStack> adminTree(BlazeMCLoginPlugin plugin, String name) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(name)
                .requires(stack -> allowAdmin(stack.getSender()))
                .executes(ctx -> dispatch(plugin, ctx));
        flagSub(plugin, root, "premiumusersautologin");
        flagSub(plugin, root, "premiumauthlobby");
        playerSub(plugin, root, "debug");
        playerSub(plugin, root, "info");
        playerSub(plugin, root, "unregister");
        playerSub(plugin, root, "resetpassword");
        playerSub(plugin, root, "lock");
        playerSub(plugin, root, "unlock");
        playerSub(plugin, root, "session");
        playerSub(plugin, root, "invalidate-session");
        worldSub(plugin, root, "setauthworld");
        worldSub(plugin, root, "setdefaultlobbyworld");
        for (String sub : List.of(
                "help", "version", "readiness", "premiumusers", "reload", "status", "accounts", "backup", "migrate",
                "language", "setauthlobby", "setauthworldspawn", "setdefaultlobbyspawn")) {
            root.then(Commands.literal(sub).executes(ctx -> dispatch(plugin, ctx, sub)));
        }
        return root.build();
    }

    private static void flagSub(BlazeMCLoginPlugin plugin, LiteralArgumentBuilder<CommandSourceStack> root, String sub) {
        root.then(Commands.literal(sub)
                .executes(ctx -> dispatch(plugin, ctx, sub))
                .then(Commands.argument("value", StringArgumentType.word())
                        .suggests(PaperBrigadierBootstrap::suggestBoolean)
                        .executes(ctx -> dispatch(plugin, ctx, sub, StringArgumentType.getString(ctx, "value")))));
    }

    private static void playerSub(BlazeMCLoginPlugin plugin, LiteralArgumentBuilder<CommandSourceStack> root, String sub) {
        root.then(Commands.literal(sub)
                .executes(ctx -> dispatch(plugin, ctx, sub))
                .then(Commands.argument("player", StringArgumentType.word())
                        .executes(ctx -> dispatch(plugin, ctx, sub, StringArgumentType.getString(ctx, "player")))));
    }

    private static void worldSub(BlazeMCLoginPlugin plugin, LiteralArgumentBuilder<CommandSourceStack> root, String sub) {
        root.then(Commands.literal(sub)
                .executes(ctx -> dispatch(plugin, ctx, sub))
                .then(Commands.argument("world", StringArgumentType.greedyString())
                        .executes(ctx -> dispatch(plugin, ctx, sub, StringArgumentType.getString(ctx, "world")))));
    }

    private static CompletableFuture<Suggestions> suggestBoolean(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        String remaining = builder.getRemaining().toLowerCase();
        for (String value : List.of("true", "false")) {
            if (value.startsWith(remaining)) {
                builder.suggest(value);
            }
        }
        return builder.buildFuture();
    }

    private static boolean allowAdmin(CommandSender sender) {
        return !(sender instanceof Player) || sender.hasPermission(PluginConstants.PERM_ADMIN);
    }

    private static int dispatch(BlazeMCLoginPlugin plugin, CommandContext<CommandSourceStack> context, String... args) {
        AdminCommand admin = plugin.adminCommand();
        if (admin == null) {
            return 0;
        }
        admin.execute(context.getSource().getSender(), args);
        return 1;
    }

    private static int runLogin(BlazeMCLoginPlugin plugin, CommandContext<CommandSourceStack> context, boolean usageOnly) {
        Player player = playerFrom(context);
        if (player == null) {
            return 0;
        }
        PlayerCommands commands = plugin.playerCommands();
        if (commands == null) {
            return 0;
        }
        if (usageOnly) {
            commands.executeLogin(player, "");
            return 1;
        }
        commands.executeLogin(player, StringArgumentType.getString(context, "password"));
        return 1;
    }

    private static int runRegister(BlazeMCLoginPlugin plugin, CommandContext<CommandSourceStack> context, boolean usageOnly) {
        Player player = playerFrom(context);
        if (player == null) {
            return 0;
        }
        PlayerCommands commands = plugin.playerCommands();
        if (commands == null) {
            return 0;
        }
        if (usageOnly) {
            commands.executeRegister(player, null, null);
            return 1;
        }
        commands.executeRegister(
                player,
                StringArgumentType.getString(context, "password"),
                StringArgumentType.getString(context, "confirm_password")
        );
        return 1;
    }

    private static Player playerFrom(CommandContext<CommandSourceStack> context) {
        if (context.getSource().getExecutor() instanceof Player player) {
            return player;
        }
        if (context.getSource().getSender() instanceof Player player) {
            return player;
        }
        return null;
    }
}
