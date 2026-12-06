package net.blazemc.login.paper.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.List;
import net.blazemc.login.paper.BlazeMCLoginPlugin;

/**
 * Registers Brigadier argument nodes so {@code /login} and {@code /register}
 * are suggested as complete commands instead of appearing red in the client.
 * Execution stays on the Bukkit {@code plugin.yml} command executor.
 */
public final class PaperBrigadierBootstrap {

    private PaperBrigadierBootstrap() {
    }

    public static void install(BlazeMCLoginPlugin plugin) {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            Commands commands = event.registrar();
            commands.register(
                    Commands.literal("login")
                            .then(Commands.argument("password", StringArgumentType.greedyString()))
                            .build(),
                    "Authenticate with your password",
                    List.of("l", "log")
            );
            commands.register(
                    Commands.literal("register")
                            .then(Commands.argument("password", StringArgumentType.word())
                                    .then(Commands.argument("confirm_password", StringArgumentType.word())))
                            .build(),
                    "Register a new account",
                    List.of("reg")
            );
        });
    }
}
