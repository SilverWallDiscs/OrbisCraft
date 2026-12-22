package dev.silverwall.orbiscraft.block;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import dev.silverwall.orbiscraft.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Finds the ship as a three-dimensional group of face-connected, non-air blocks.
 *
 * The pilot seat is the interaction point. A connected Launch Platform block
 * marks the ship anchor; only the block immediately below that anchor is
 * excluded so the ground supporting the anchor is not mistaken for the ship.
 * The scan visits occupied blocks only and never force-loads chunks.
 */
public final class ShipValidator {
    public static final int MAX_CONNECTED_BLOCKS = 4_096;
    private static final int BLOCKS_PER_THRUSTER = 32;
    private static final Direction[] DIRECTIONS = Direction.values();

    private ShipValidator() {
    }

    public static void validateAndNotify(Level level, BlockPos seatPos, Player player) {
        Validation validation = validate(level, seatPos);

        if (validation.anchorPos() != null
                && level.getBlockEntity(validation.anchorPos()) instanceof LaunchPlatformBlockEntity anchor) {
            anchor.setConnectedToWorld(validation.failure() == Failure.WORLD_CONNECTED);
        }

        Component message = switch (validation.failure()) {
            case NO_ANCHOR -> Component.translatable("message.orbiscraft.ship.validation.no_anchor");
            case UNLOADED_CHUNK -> Component.translatable("message.orbiscraft.ship.validation.unloaded");
            case WORLD_CONNECTED -> Component.translatable(
                    "message.orbiscraft.ship.validation.world_connected",
                    MAX_CONNECTED_BLOCKS
            );
            case NONE -> createSummary(validation);
        };

        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.sendSystemMessage(message, true);
        }
    }

    private static Component createSummary(Validation validation) {
        int requiredThrusters = requiredThrusters(validation.structureBlocks());
        if (validation.isValid()) {
            return Component.translatable(
                    "message.orbiscraft.ship.validation.success",
                    validation.structureBlocks(),
                    validation.thrusters(),
                    requiredThrusters
            );
        }

        return Component.translatable(
                "message.orbiscraft.ship.validation.failed",
                validation.structureBlocks(),
                presence(validation.pilotSeats() > 0),
                presence(validation.oxygenators() > 0),
                presence(validation.hasSealedRoom()),
                validation.thrusters(),
                requiredThrusters
        );
    }

    private static Component presence(boolean present) {
        return Component.translatable(
                present
                        ? "message.orbiscraft.ship.validation.present"
                        : "message.orbiscraft.ship.validation.missing"
        );
    }

    private static Validation validate(Level level, BlockPos seatPos) {
        if (!level.isInWorldBounds(seatPos) || !level.hasChunkAt(seatPos)
                || !level.getBlockState(seatPos).is(ModBlocks.PILOT_SEAT)) {
            return Validation.failure(Failure.NO_ANCHOR, null);
        }

        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<Long> discovered = new HashSet<>();

        BlockPos anchorPos = null;
        BlockPos ignoredGroundPos = null;
        BlockPos blockBelowSeat = seatPos.below();
        if (level.isInWorldBounds(blockBelowSeat)
                && level.hasChunkAt(blockBelowSeat)
                && level.getBlockState(blockBelowSeat).is(ModBlocks.LAUNCH_PLATFORM)) {
            anchorPos = blockBelowSeat.immutable();
            ignoredGroundPos = anchorPos.below().immutable();
        }

        int structureBlocks = 0;
        int pilotSeats = 0;
        int oxygenators = 0;
        int thrusters = 0;
        boolean sealedRoom = false;

        pending.add(seatPos.immutable());
        discovered.add(seatPos.asLong());

        while (!pending.isEmpty()) {
            BlockPos current = pending.removeFirst();

            // If another path reached the anchor's support block before the
            // anchor was processed, discard it. A separate path into terrain
            // is still detected as a genuine connection to the world.
            if (ignoredGroundPos != null && current.equals(ignoredGroundPos)) {
                continue;
            }

            if (!level.isInWorldBounds(current) || !level.hasChunkAt(current)) {
                return Validation.failure(Failure.UNLOADED_CHUNK, anchorPos);
            }

            BlockState state = level.getBlockState(current);
            if (state.isAir()) {
                continue;
            }

            structureBlocks++;
            if (structureBlocks > MAX_CONNECTED_BLOCKS) {
                return Validation.worldConnected(anchorPos);
            }

            if (state.is(ModBlocks.PILOT_SEAT)) {
                pilotSeats++;
            } else if (state.is(ModBlocks.OXYGENATOR)) {
                oxygenators++;
                if (!sealedRoom
                        && level.getBlockEntity(current) instanceof OxygenatorBlockEntity oxygenator) {
                    sealedRoom = oxygenator.isRoomSealed() && oxygenator.getRoomAirBlocks() > 0;
                }
            } else if (state.is(ModBlocks.THRUSTER)) {
                thrusters++;
            }

            // If the anchor was not directly below the seat, find it anywhere
            // in the same connected structure. Only its underside is ignored.
            if (anchorPos == null && state.is(ModBlocks.LAUNCH_PLATFORM)) {
                anchorPos = current.immutable();
                ignoredGroundPos = anchorPos.below().immutable();
            }

            for (Direction direction : DIRECTIONS) {
                if (anchorPos != null && current.equals(anchorPos) && direction == Direction.DOWN) {
                    continue;
                }

                BlockPos neighbor = current.relative(direction);
                if (!level.isInWorldBounds(neighbor)) {
                    continue;
                }
                if (ignoredGroundPos != null && neighbor.equals(ignoredGroundPos)) {
                    continue;
                }
                if (!level.hasChunkAt(neighbor)) {
                    return Validation.failure(Failure.UNLOADED_CHUNK, anchorPos);
                }

                if (discovered.add(neighbor.asLong())
                        && !level.getBlockState(neighbor).isAir()) {
                    pending.addLast(neighbor.immutable());
                }
            }
        }

        if (anchorPos == null) {
            return Validation.failure(Failure.NO_ANCHOR, null);
        }

        return new Validation(
                Failure.NONE,
                structureBlocks,
                pilotSeats,
                oxygenators,
                sealedRoom,
                thrusters,
                anchorPos
        );
    }

    private static int requiredThrusters(int structureBlocks) {
        return (structureBlocks + BLOCKS_PER_THRUSTER - 1) / BLOCKS_PER_THRUSTER;
    }

    private enum Failure {
        NONE,
        NO_ANCHOR,
        UNLOADED_CHUNK,
        WORLD_CONNECTED
    }

    private record Validation(
            Failure failure,
            int structureBlocks,
            int pilotSeats,
            int oxygenators,
            boolean hasSealedRoom,
            int thrusters,
            BlockPos anchorPos
    ) {
        private boolean isValid() {
            return failure == Failure.NONE
                    && structureBlocks > 0
                    && pilotSeats > 0
                    && oxygenators > 0
                    && hasSealedRoom
                    && thrusters >= requiredThrusters(structureBlocks);
        }

        private static Validation failure(Failure failure, BlockPos anchorPos) {
            return new Validation(failure, 0, 0, 0, false, 0, anchorPos);
        }

        private static Validation worldConnected(BlockPos anchorPos) {
            return new Validation(Failure.WORLD_CONNECTED, 0, 0, 0, false, 0, anchorPos);
        }
    }
}
