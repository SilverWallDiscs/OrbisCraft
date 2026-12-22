package dev.silverwall.orbiscraft.block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;

import dev.silverwall.orbiscraft.registry.ModBlockTags;
import dev.silverwall.orbiscraft.registry.ModBlocks;

/**
 * Bounded flood-fill that finds the passable volume touching an oxygenator.
 *
 * Full-collision blocks seal the room. The OrbisCraft sealed door is treated
 * as a full airtight wall while closed, and as traversable space while open.
 * Tagged vegetation is always traversable interior, even when its collision
 * shape is full-block. Other non-solid blocks are also traversable.
 * Unloaded chunks are never force-loaded by the scan.
 *
 * Every position inspected by the flood-fill is returned as a dependency.
 * This includes interior cells, solid boundary cells and unloaded positions,
 * allowing RoomScanTracker to invalidate only scans affected by a block edit.
 */
public final class RoomScanner {
    public static final int MAX_ROOM_AIR_BLOCKS = 4_096;
    public static final int AIR_BLOCKS_PER_REQUIRED_PLANT = 16;

    private RoomScanner() {
    }

    public static Result scan(Level level, BlockPos oxygenatorPos) {
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<Long> discovered = new HashSet<>();
        List<BlockPos> interiorPositions = new ArrayList<>();
        Set<BlockPos> checkedPositions = new HashSet<>();

        int airBlocks = 0;
        int vegetationBlocks = 0;

        for (Direction direction : Direction.values()) {
            BlockPos adjacent = oxygenatorPos.relative(direction);
            checkedPositions.add(adjacent.immutable());
            Cell cell = inspect(level, adjacent);

            if (cell == Cell.WALL) {
                continue;
            }
            if (cell == Cell.UNLOADED) {
                return failure(airBlocks, vegetationBlocks, interiorPositions, checkedPositions, Failure.UNLOADED_CHUNK);
            }
            if (cell == Cell.OUT_OF_BOUNDS) {
                return failure(airBlocks, vegetationBlocks, interiorPositions, checkedPositions, Failure.OUT_OF_BOUNDS);
            }

            if (discovered.add(adjacent.asLong())) {
                pending.addLast(adjacent.immutable());
            }
        }

        if (pending.isEmpty()) {
            return failure(0, 0, interiorPositions, checkedPositions, Failure.NO_INTERIOR);
        }

        while (!pending.isEmpty()) {
            BlockPos current = pending.removeFirst();
            BlockState state = level.getBlockState(current);

            airBlocks++;
            interiorPositions.add(current);
            if (isVegetation(state)) {
                vegetationBlocks++;
            }

            for (Direction direction : Direction.values()) {
                BlockPos neighbor = current.relative(direction);

                if (discovered.contains(neighbor.asLong())) {
                    continue;
                }

                checkedPositions.add(neighbor.immutable());
                Cell cell = inspect(level, neighbor);
                if (cell == Cell.WALL) {
                    continue;
                }
                if (cell == Cell.UNLOADED) {
                    return failure(airBlocks, vegetationBlocks, interiorPositions, checkedPositions, Failure.UNLOADED_CHUNK);
                }
                if (cell == Cell.OUT_OF_BOUNDS) {
                    return failure(airBlocks, vegetationBlocks, interiorPositions, checkedPositions, Failure.OUT_OF_BOUNDS);
                }

                discovered.add(neighbor.asLong());
                if (discovered.size() > MAX_ROOM_AIR_BLOCKS) {
                    return failure(airBlocks, vegetationBlocks, interiorPositions, checkedPositions, Failure.TOO_LARGE);
                }
                pending.addLast(neighbor.immutable());
            }
        }

        return new Result(
                true,
                airBlocks,
                vegetationBlocks,
                List.copyOf(interiorPositions),
                Set.copyOf(checkedPositions),
                Failure.NONE
        );
    }

    private static Result failure(
            int airBlocks,
            int vegetationBlocks,
            List<BlockPos> interiorPositions,
            Set<BlockPos> checkedPositions,
            Failure failure
    ) {
        return new Result(
                false,
                airBlocks,
                vegetationBlocks,
                List.copyOf(interiorPositions),
                Set.copyOf(checkedPositions),
                failure
        );
    }

    private static Cell inspect(Level level, BlockPos pos) {
        if (!level.isInWorldBounds(pos)) {
            return Cell.OUT_OF_BOUNDS;
        }
        if (!level.hasChunkAt(pos)) {
            return Cell.UNLOADED;
        }

        BlockState state = level.getBlockState(pos);

        // Vegetation is interior even if its collision shape is full-block.
        if (isVegetation(state)) {
            return Cell.INTERIOR;
        }

        // A closed OrbisCraft sealed door closes the room even though its
        // physical door panel has a thin collision shape. An open door leaks.
        if (state.is(ModBlocks.SEALED_DOOR)) {
            return state.getValue(DoorBlock.OPEN) ? Cell.INTERIOR : Cell.WALL;
        }

        if (Block.isShapeFullBlock(state.getCollisionShape(level, pos))) {
            return Cell.WALL;
        }

        // Normal doors and non-solid decorations remain passable and leak air.
        return Cell.INTERIOR;
    }

    private static boolean isVegetation(BlockState state) {
        return state.is(ModBlockTags.OXYGEN_PRODUCING_VEGETATION);
    }

    private enum Cell {
        INTERIOR,
        WALL,
        UNLOADED,
        OUT_OF_BOUNDS
    }

    public enum Failure {
        NONE,
        UNLOADED_CHUNK,
        OUT_OF_BOUNDS,
        TOO_LARGE,
        NO_INTERIOR
    }

    public record Result(
            boolean sealed,
            int airBlocks,
            int vegetationBlocks,
            List<BlockPos> interiorPositions,
            Set<BlockPos> checkedPositions,
            Failure failure
    ) {
        public int requiredVegetationBlocks() {
            return airBlocks == 0
                    ? 0
                    : (airBlocks + AIR_BLOCKS_PER_REQUIRED_PLANT - 1) / AIR_BLOCKS_PER_REQUIRED_PLANT;
        }

        public boolean canProduceOxygen() {
            return sealed && airBlocks > 0 && vegetationBlocks >= requiredVegetationBlocks();
        }
    }
}
