package dev.silverwall.orbiscraft.command;

import net.minecraft.commands.arguments.IntegerArgument;
import dev.silverwall.orbiscraft.block.RoomScanTracker;
import dev.silverwall.orbiscraft.block.ShipBlueprint;
import dev.silverwall.orbiscraft.block.ShipTravelSavedData;
import dev.silverwall.orbiscraft.registry.ModBlocks;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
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

                                                                    if (!isOperator(player, context.getSource().getServer())) {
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
                                        .then(Commands.literal("travel")
                                                .then(Commands.literal("status")
                                                        .executes(context -> {
                                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                                            if (!isOperator(player, context.getSource().getServer())) {
                                                                context.getSource().sendFailure(Component.translatable(
                                                                        "message.orbiscraft.ship.travel.permission"));
                                                                return 0;
                                                            }

                                                            ShipTravelSavedData data = ShipTravelSavedData.get(
                                                                    context.getSource().getServer());
                                                            Component message;
                                                            if (!data.hasRecord()) {
                                                                message = Component.translatable(
                                                                        "message.orbiscraft.ship.travel.empty");
                                                            } else {
                                                                message = Component.translatable(
                                                                        "message.orbiscraft.ship.travel.status",
                                                                        data.getPhase(),
                                                                        data.getSourceDimension(),
                                                                        formatPos(data.getSourceAnchor()),
                                                                        data.getDestinationDimension(),
                                                                        formatPos(data.getDestinationAnchor()),
                                                                        data.getElapsedSeconds(),
                                                                        data.getDurationSeconds(),
                                                                        data.getProgressPercent(),
                                                                        data.isActive()
                                                                );
                                                            }

                                                            context.getSource().sendSuccess(() -> message, false);
                                                            return 1;
                                                        })
                                                )
                                                .then(Commands.literal("debug")
                                                        .then(Commands.literal("start")
                                                                .then(Commands.argument("sourceDimension",
                                                                                DimensionArgument.dimension())
                                                                        .then(Commands.argument("sourceAnchor",
                                                                                        BlockPosArgument.blockPos())
                                                                                .then(Commands.argument("destinationDimension",
                                                                                                DimensionArgument.dimension())
                                                                                        .then(Commands.argument("destinationAnchor",
                                                                                                        BlockPosArgument.blockPos())
                                                                                                .then(Commands.argument("durationTicks",
                                                                                                                IntegerArgument.integer(20, 72000))
                                                                                                        .executes(context -> {
                                                                                                            ServerPlayer player = context.getSource()
                                                                                                                    .getPlayerOrException();
                                                                                                            if (!isOperator(player, context.getSource().getServer())) {
                                                                                                                context.getSource().sendFailure(
                                                                                                                        Component.translatable(
                                                                                                                                "message.orbiscraft.ship.travel.permission"));
                                                                                                                return 0;
                                                                                                            }

                                                                                                            ServerLevel sourceLevel = DimensionArgument.getDimension(context, "sourceDimension");
                                                                                                            ServerLevel destinationLevel = DimensionArgument.getDimension(
                                                                                                                    context, "destinationDimension");
                                                                                                            BlockPos sourceAnchor =
                                                                                                                    BlockPosArgument.getBlockPos(
                                                                                                                            context, "sourceAnchor");
                                                                                                            if (!sourceLevel.isInWorldBounds(sourceAnchor)
                                                                                                                    || !sourceLevel.hasChunkAt(sourceAnchor)
                                                                                                                    || !sourceLevel.getBlockState(sourceAnchor)
                                                                                                                            .is(ModBlocks.LAUNCH_PLATFORM)) {
                                                                                                                context.getSource().sendFailure(
                                                                                                                        Component.translatable(
                                                                                                                                "message.orbiscraft.ship.travel.no_anchor"));
                                                                                                                return 0;
                                                                                                            }

                                                                                                            String sourceDimension = sourceLevel.dimension().identifier().toString();
                                                                                                            String destinationDimension =
                                                                                                                    destinationLevel.dimension().identifier().toString();
                                                                                                            BlockPos destinationAnchor =
                                                                                                                    BlockPosArgument.getBlockPos(
                                                                                                                            context, "destinationAnchor");
                                                                                                            ShipBlueprint.DestinationCheck destinationCheck =
                                                                                                                    ShipBlueprint.validateDestination(
                                                                                                                            sourceLevel,
                                                                                                                            sourceAnchor,
                                                                                                                            destinationLevel,
                                                                                                                            destinationAnchor
                                                                                                                    );
                                                                                                            if (!destinationCheck.success()) {
                                                                                                                context.getSource().sendFailure(
                                                                                                                        travelDestinationFailureMessage(
                                                                                                                                destinationCheck.failure()
                                                                                                                        )
                                                                                                                );
                                                                                                                return 0;
                                                                                                            }

                                                                                                            int durationTicks =
                                                                                                                    IntegerArgument.getInteger(
                                                                                                                            context, "durationTicks");

                                                                                                            ShipTravelSavedData data =
                                                                                                                    ShipTravelSavedData.get(
                                                                                                                            context.getSource().getServer());
                                                                                                            boolean started = data.beginSimulation(
                                                                                                                    sourceDimension,
                                                                                                                    sourceAnchor,
                                                                                                                    destinationDimension,
                                                                                                                    destinationAnchor,
                                                                                                                    durationTicks,
                                                                                                                    context.getSource().getServer()
                                                                                                                            .overworld().getGameTime()
                                                                                                            );
                                                                                                            if (!started) {
                                                                                                                context.getSource().sendFailure(
                                                                                                                        Component.translatable(
                                                                                                                                "message.orbiscraft.ship.travel.already_active"));
                                                                                                                return 0;
                                                                                                            }

                                                                                                            context.getSource().sendSuccess(
                                                                                                                    () -> Component.translatable(
                                                                                                                            "message.orbiscraft.ship.travel.destination_clear",
                                                                                                                            destinationCheck.checkedBlocks(),
                                                                                                                            destinationCheck.checkedBlockEntities(),
                                                                                                                            destinationCheck.checkedEntities()
                                                                                                                    ),
                                                                                                                    false
                                                                                                            );
                                                                                                            Component message = Component.translatable(
                                                                                                                    "message.orbiscraft.ship.travel.started",
                                                                                                                    durationTicks / 20);
                                                                                                            context.getSource().sendSuccess(() -> message, false);
                                                                                                            return 1;
                                                                                                        })
                                                                                                )
                                                                                        )
                                                                                )
                                                                        )
                                                                )
                                                        )
                                                        .then(Commands.literal("clear")
                                                                .executes(context -> {
                                                                    ServerPlayer player = context.getSource()
                                                                            .getPlayerOrException();
                                                                    if (!isOperator(player, context.getSource().getServer())) {
                                                                        context.getSource().sendFailure(Component.translatable(
                                                                                "message.orbiscraft.ship.travel.permission"));
                                                                        return 0;
                                                                    }

                                                                    ShipTravelSavedData.get(
                                                                            context.getSource().getServer()).clear();
                                                                    context.getSource().sendSuccess(
                                                                            () -> Component.translatable(
                                                                                    "message.orbiscraft.ship.travel.cleared"),
                                                                            false
                                                                    );
                                                                    return 1;
                                                                })
                                                        )
                                                )
                                        )
                                )
                )
        );
    }

    private static boolean isOperator(ServerPlayer player, MinecraftServer server) {
        return server.getPlayerList().isOp(player.nameAndId());
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private static Component travelDestinationFailureMessage(ShipBlueprint.Failure failure) {
        return Component.translatable(switch (failure) {
            case NO_PILOT_SEAT -> "message.orbiscraft.ship.travel.no_seat";
            case NO_ANCHOR -> "message.orbiscraft.ship.travel.no_anchor";
            case UNLOADED_CHUNK -> "message.orbiscraft.ship.travel.destination_unloaded";
            case TOO_LARGE -> "message.orbiscraft.ship.travel.ship_too_large";
            case TOO_MANY_ENTITIES -> "message.orbiscraft.ship.travel.ship_too_many_entities";
            case TARGET_OUT_OF_BOUNDS -> "message.orbiscraft.ship.travel.destination_out_of_bounds";
            case TARGET_OCCUPIED -> "message.orbiscraft.ship.travel.destination_occupied";
            case ENTITY_OUT_OF_BOUNDS -> "message.orbiscraft.ship.travel.destination_entity_out_of_bounds";
            case BLOCK_ENTITY_RESTORE_FAILED -> "message.orbiscraft.ship.travel.preflight_failed";
            case ENTITY_LOAD_FAILED -> "message.orbiscraft.ship.travel.preflight_failed";
            case PLACEMENT_FAILED -> "message.orbiscraft.ship.travel.preflight_failed";
            case NONE -> "message.orbiscraft.ship.travel.preflight_failed";
        });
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
