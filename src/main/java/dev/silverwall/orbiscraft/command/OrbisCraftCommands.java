package dev.silverwall.orbiscraft.command;

import dev.silverwall.orbiscraft.block.RoomScanTracker;
import dev.silverwall.orbiscraft.block.ShipBlueprint;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Diagnostic commands for OrbisCraft survival systems and ship construction.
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
                                .then(Commands.literal("ship")
                                        .then(Commands.literal("copy")
                                                .then(Commands.argument("seat", BlockPosArgument.blockPos())
                                                        .then(Commands.argument("target", BlockPosArgument.blockPos())
                                                                .executes(context -> {
                                                                    ServerPlayer player = context.getSource()
                                                                            .getPlayerOrException();
                                                                    ServerLevel level = context.getSource().getLevel();
                                                                    BlockPos seatPos = BlockPosArgument.getBlockPos(
                                                                            context, "seat");
                                                                    BlockPos targetAnchor = BlockPosArgument.getBlockPos(
                                                                            context, "target");

                                                                    if (!level.getServer().getPlayerList()
                                                                            .isOp(player.nameAndId())) {
                                                                        context.getSource().sendFailure(
                                                                                Component.translatable(
                                                                                        "message.orbiscraft.ship.copy.permission"));
                                                                        return 0;
                                                                    }

                                                                    ShipBlueprint.CopyResult result =
                                                                            ShipBlueprint.copy(level, seatPos, targetAnchor);

                                                                    Component message = result.success()
                                                                            ? Component.translatable(
                                                                                    "message.orbiscraft.ship.copy.success",
                                                                                    result.copiedBlocks(),
                                                                                    result.copiedBlockEntities(),
                                                                                    result.copiedEntities())
                                                                            : copyFailureMessage(result.failure());

                                                                    context.getSource().sendSuccess(() -> message, false);
                                                                    return result.success() ? 1 : 0;
                                                                })
                                                        )
                                                )
                                        )
                                )
                )
        );
    }

    private static Component copyFailureMessage(ShipBlueprint.Failure failure) {
        return Component.translatable(switch (failure) {
            case NO_PILOT_SEAT -> "message.orbiscraft.ship.copy.no_seat";
            case NO_ANCHOR -> "message.orbiscraft.ship.copy.no_anchor";
            case UNLOADED_CHUNK -> "message.orbiscraft.ship.copy.unloaded";
            case TOO_LARGE -> "message.orbiscraft.ship.copy.too_large";
            case TOO_MANY_ENTITIES -> "message.orbiscraft.ship.copy.too_many_entities";
            case TARGET_OUT_OF_BOUNDS -> "message.orbiscraft.ship.copy.out_of_bounds";
            case TARGET_OCCUPIED -> "message.orbiscraft.ship.copy.target_occupied";
            case ENTITY_OUT_OF_BOUNDS -> "message.orbiscraft.ship.copy.entity_out_of_bounds";
            case BLOCK_ENTITY_RESTORE_FAILED -> "message.orbiscraft.ship.copy.block_entity_failed";
            case ENTITY_LOAD_FAILED -> "message.orbiscraft.ship.copy.entity_failed";
            case PLACEMENT_FAILED -> "message.orbiscraft.ship.copy.placement_failed";
            case NONE -> "message.orbiscraft.ship.copy.placement_failed";
        });
    }
}
