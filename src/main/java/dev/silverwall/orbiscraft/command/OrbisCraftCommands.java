package dev.silverwall.orbiscraft.command;

import dev.silverwall.orbiscraft.block.RoomScanTracker;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * In-game diagnostic command for checking breathable room oxygen.
 */
public final class OrbisCraftCommands {
    private OrbisCraftCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
                dispatcher.register(
                        Commands.literal("orbiscraft")
                                .then(Commands.literal("air")
                                        .executes(context -> {
                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                            boolean breathable = RoomScanTracker.isPositionInOxygenatedRoom(
                                                    player.level(),
                                                    player.blockPosition()
                                            );

                                            context.getSource().sendSuccess(
                                                    () -> Component.translatable(
                                                            breathable
                                                                    ? "commands.orbiscraft.air.breathable"
                                                                    : "commands.orbiscraft.air.none"
                                                    ),
                                                    false
                                            );
                                            return 1;
                                        })
                                )
                )
        );
    }
}
