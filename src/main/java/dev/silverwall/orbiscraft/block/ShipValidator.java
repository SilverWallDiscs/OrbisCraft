package dev.silverwall.orbiscraft.block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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
 * Server-side validation for the connected launch-platform footprint.
 *
 * Spacecraft components are counted in the block directly above each platform
 * tile. The horizontal flood-fill never loads chunks and has a strict tile cap.
 */
public final class ShipValidator {
    public static final int MAX_PLATFORM_TILES = 4_096;

    private static final Direction[] HORIZONTAL_DIRECTIONS = {
            Direction.NORTH,
            Direction.SOUTH,
            Direction.WEST,
            Direction.EAST
    };

    private ShipValidator() {
    }

    public static void validateAndNotify(Level level, BlockPos seatPos, Player player) {
        Validation validation = validate(level, seatPos);

        Component message = switch (validation.failure()) {
            case NO_PLATFORM -> Component.translatable(
                    "message.orbiscraft.ship.validation.no_platform");
            case UNLOADED_CHUNK -> Component.translatable(
                    "message.orbiscraft.ship.validation.unloaded");
            case TOO_LARGE -> Component.translatable(
                    "message.orbiscraft.ship.validation.too_large");
            case NONE -> createSummary(validation);
        };

        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.sendSystemMessage(message, true);
        }
    }

    private static Component createSummary(Validation validation) {
        int requiredThrusters = requiredThrusters(validation.platformTiles());
        if (validation.isValid()) {
            return Component.translatable(
                    "message.orbiscraft.ship.validation.success",
                    validation.platformTiles(),
                    validation.thrusters(),
                    requiredThrusters
            );
        }

        return Component.translatable(
                "message.orbiscraft.ship.validation.failed",
                validation.platformTiles(),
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
        BlockPos platformStart = seatPos.below();
        if (!level.isInWorldBounds(platformStart)
                || !level.hasChunkAt(platformStart)
                || !level.getBlockState(platformStart).is(ModBlocks.LAUNCH_PLATFORM)) {
            return Validation.failure(Failure.NO_PLATFORM);
        }

        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        List<BlockPos> platformTiles = new ArrayList<>();
        Set<Long> discovered = new HashSet<>();

        pending.add(platformStart.immutable());
        discovered.add(platformStart.asLong());

        while (!pending.isEmpty()) {
            BlockPos current = pending.removeFirst();
            platformTiles.add(current);

            if (platformTiles.size() > MAX_PLATFORM_TILES) {
                return Validation.failure(Failure.TOO_LARGE);
            }

            for (Direction direction : HORIZONTAL_DIRECTIONS) {
                BlockPos neighbor = current.relative(direction);

                if (!level.isInWorldBounds(neighbor)) {
                    continue;
                }
                if (!level.hasChunkAt(neighbor)) {
                    return Validation.failure(Failure.UNLOADED_CHUNK);
                }

                if (level.getBlockState(neighbor).is(ModBlocks.LAUNCH_PLATFORM)
                        && discovered.add(neighbor.asLong())) {
                    pending.addLast(neighbor.immutable());
                }
            }
        }

        int pilotSeats = 0;
        int oxygenators = 0;
        int thrusters = 0;
        boolean sealedRoom = false;

        for (BlockPos tile : platformTiles) {
            BlockPos componentPos = tile.above();
            BlockState component = level.getBlockState(componentPos);

            if (component.is(ModBlocks.PILOT_SEAT)) {
                pilotSeats++;
            } else if (component.is(ModBlocks.OXYGENATOR)) {
                oxygenators++;
                if (!sealedRoom
                        && level.getBlockEntity(componentPos) instanceof OxygenatorBlockEntity oxygenator) {
                    sealedRoom = oxygenator.isRoomSealed() && oxygenator.getRoomAirBlocks() > 0;
                }
            } else if (component.is(ModBlocks.THRUSTER)) {
                thrusters++;
            }
        }

        return new Validation(
                Failure.NONE,
                platformTiles.size(),
                pilotSeats,
                oxygenators,
                sealedRoom,
                thrusters
        );
    }

    private static int requiredThrusters(int platformTiles) {
        return (platformTiles + 31) / 32;
    }

    private enum Failure {
        NONE,
        NO_PLATFORM,
        UNLOADED_CHUNK,
        TOO_LARGE
    }

    private record Validation(
            Failure failure,
            int platformTiles,
            int pilotSeats,
            int oxygenators,
            boolean hasSealedRoom,
            int thrusters
    ) {
        private boolean isValid() {
            return failure == Failure.NONE
                    && platformTiles > 0
                    && pilotSeats > 0
                    && oxygenators > 0
                    && hasSealedRoom
                    && thrusters >= requiredThrusters(platformTiles);
        }

        private static Validation failure(Failure failure) {
            return new Validation(failure, 0, 0, 0, false, 0);
        }
    }
}
