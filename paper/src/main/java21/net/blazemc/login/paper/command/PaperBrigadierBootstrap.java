package net.blazemc.login.paper.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.List;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import org.bukkit.entity.Player;

/**
 * Registers executable Brigadier nodes for {@code /login} and {@code /register}.
 * Argument nodes without {@code executes()} make the client/server report
 * "Command incomplete" even when the player typed the password.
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
        });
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
