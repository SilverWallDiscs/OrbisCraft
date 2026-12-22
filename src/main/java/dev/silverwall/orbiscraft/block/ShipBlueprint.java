package dev.silverwall.orbiscraft.block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import dev.silverwall.orbiscraft.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Captures and duplicates the block-state layout of a connected spacecraft.
 *
 * The capture is relative to the Launch Platform anchor. BlockState objects
 * are kept unchanged so directional properties such as facing, axis, rotation,
 * hinge, half and door state survive the copy. Block entity data and entities
 * are intentionally left for roadmap item 4.4.
 */
public final class ShipBlueprint {
    private static final Direction[] DIRECTIONS = Direction.values();

    private ShipBlueprint() {
    }

    public static CopyResult copy(ServerLevel level, BlockPos pilotSeatPos, BlockPos targetAnchorPos) {
        CaptureResult capture = capture(level, pilotSeatPos);
        if (!capture.success()) {
            return CopyResult.failure(capture.failure());
        }

        ShipBlueprintData blueprint = capture.blueprint();
        List<Placement> placements = new ArrayList<>(blueprint.blocks().size());

        // Validate the complete destination before changing the world. We only
        // copy into empty cells, so the operation cannot overwrite a base.
        for (BlueprintBlock block : blueprint.blocks()) {
            BlockPos destination = targetAnchorPos.offset(block.relativePos());
            if (!level.isInWorldBounds(destination)) {
                return CopyResult.failure(Failure.TARGET_OUT_OF_BOUNDS);
            }
            if (!level.hasChunkAt(destination)) {
                return CopyResult.failure(Failure.UNLOADED_CHUNK);
            }
            if (!level.getBlockState(destination).isAir()) {
                return CopyResult.failure(Failure.TARGET_OCCUPIED);
            }
            placements.add(new Placement(destination, block.state()));
        }

        // Put lower blocks first so multiblock structures such as doors can
        // establish their lower half before their upper half is placed.
        placements.sort(Comparator
                .comparingInt((Placement placement) -> placement.pos().getY())
                .thenComparingInt(placement -> placement.pos().getZ())
                .thenComparingInt(placement -> placement.pos().getX()));

        List<BlockPos> placed = new ArrayList<>(placements.size());
        for (Placement placement : placements) {
            if (!level.setBlock(placement.pos(), placement.state(), Block.UPDATE_ALL)) {
                // Best-effort rollback: preflight ensured these positions were
                // empty and no partial copy should be left behind on failure.
                for (BlockPos placedPos : placed) {
                    level.setBlock(placedPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                return CopyResult.failure(Failure.PLACEMENT_FAILED);
            }
            placed.add(placement.pos());
        }

        return CopyResult.success(placements.size());
    }

    private static CaptureResult capture(ServerLevel level, BlockPos pilotSeatPos) {
        if (!level.isInWorldBounds(pilotSeatPos)
                || !level.hasChunkAt(pilotSeatPos)
                || !level.getBlockState(pilotSeatPos).is(ModBlocks.PILOT_SEAT)) {
            return CaptureResult.failure(Failure.NO_PILOT_SEAT);
        }

        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<Long> discovered = new HashSet<>();
        List<AbsoluteBlock> capturedBlocks = new ArrayList<>();

        BlockPos anchorPos = null;
        BlockPos ignoredGroundPos = null;
        BlockPos belowSeat = pilotSeatPos.below();
        if (level.isInWorldBounds(belowSeat)
                && level.hasChunkAt(belowSeat)
                && level.getBlockState(belowSeat).is(ModBlocks.LAUNCH_PLATFORM)) {
            anchorPos = belowSeat.immutable();
            ignoredGroundPos = anchorPos.below().immutable();
        }

        pending.add(pilotSeatPos.immutable());
        discovered.add(pilotSeatPos.asLong());

        while (!pending.isEmpty()) {
            BlockPos current = pending.removeFirst();

            if (ignoredGroundPos != null && current.equals(ignoredGroundPos)) {
                continue;
            }
            if (!level.isInWorldBounds(current) || !level.hasChunkAt(current)) {
                return CaptureResult.failure(Failure.UNLOADED_CHUNK);
            }

            BlockState state = level.getBlockState(current);
            if (state.isAir()) {
                continue;
            }

            if (capturedBlocks.size() >= ShipValidator.MAX_CONNECTED_BLOCKS) {
                return CaptureResult.failure(Failure.TOO_LARGE);
            }

            if (anchorPos == null && state.is(ModBlocks.LAUNCH_PLATFORM)) {
                anchorPos = current.immutable();
                ignoredGroundPos = anchorPos.below().immutable();
            }

            // Keep every absolute source position until the anchor is known.
            // This also preserves blocks visited before a non-adjacent anchor
            // is found while traversing the same connected ship.
            capturedBlocks.add(new AbsoluteBlock(current.immutable(), state));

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
                    return CaptureResult.failure(Failure.UNLOADED_CHUNK);
                }

                if (discovered.add(neighbor.asLong())
                        && !level.getBlockState(neighbor).isAir()) {
                    pending.addLast(neighbor.immutable());
                }
            }
        }

        if (anchorPos == null || capturedBlocks.isEmpty()) {
            return CaptureResult.failure(Failure.NO_ANCHOR);
        }

        BlockPos finalAnchorPos = anchorPos;
        BlockPos finalIgnoredGroundPos = ignoredGroundPos;
        List<BlueprintBlock> blocks = capturedBlocks.stream()
                .filter(block -> !block.pos().equals(finalIgnoredGroundPos))
                .map(block -> new BlueprintBlock(
                        block.pos().subtract(finalAnchorPos).immutable(),
                        block.state()
                ))
                .toList();

        if (blocks.isEmpty()) {
            return CaptureResult.failure(Failure.NO_ANCHOR);
        }

        return CaptureResult.success(new ShipBlueprintData(blocks));
    }

    private record AbsoluteBlock(BlockPos pos, BlockState state) {
    }

    private record BlueprintBlock(BlockPos relativePos, BlockState state) {
    }

    private record ShipBlueprintData(List<BlueprintBlock> blocks) {
    }

    private record Placement(BlockPos pos, BlockState state) {
    }

    private record CaptureResult(Failure failure, ShipBlueprintData blueprint) {
        private boolean success() {
            return failure == Failure.NONE && blueprint != null;
        }

        private static CaptureResult success(ShipBlueprintData blueprint) {
            return new CaptureResult(Failure.NONE, blueprint);
        }

        private static CaptureResult failure(Failure failure) {
            return new CaptureResult(failure, null);
        }
    }

    public record CopyResult(Failure failure, int copiedBlocks) {
        public boolean success() {
            return failure == Failure.NONE;
        }

        private static CopyResult success(int count) {
            return new CopyResult(Failure.NONE, count);
        }

        private static CopyResult failure(Failure failure) {
            return new CopyResult(failure, 0);
        }
    }

    public enum Failure {
        NONE,
        NO_PILOT_SEAT,
        NO_ANCHOR,
        UNLOADED_CHUNK,
        TOO_LARGE,
        TARGET_OUT_OF_BOUNDS,
        TARGET_OCCUPIED,
        PLACEMENT_FAILED
    }
}
