package dev.silverwall.orbiscraft.block;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Bounded flood-fill that finds the passable volume touching an oxygenator.
 *
 * Full-collision blocks seal the room (including glass). Plants and leaves are
 * passable vegetation cells. Fluids and partial collision shapes count as leaks.
 * Unloaded chunks are never force-loaded by the scan.
 */
public final class RoomScanner {
    public static final int MAX_ROOM_AIR_BLOCKS = 4_096;
    public static final int AIR_BLOCKS_PER_REQUIRED_PLANT = 16;

    private RoomScanner() {
    }

    public static Result scan(Level level, BlockPos oxygenatorPos) {
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<Long> discovered = new HashSet<>();

        int airBlocks = 0;
        int vegetationBlocks = 0;

        for (Direction direction : Direction.values()) {
            BlockPos adjacent = oxygenatorPos.relative(direction);
            Cell cell = inspect(level, adjacent);

            if (cell == Cell.WALL) {
                continue;
            }
            if (cell == Cell.LEAK) {
                return new Result(false, airBlocks, vegetationBlocks, Failure.LEAK);
            }
            if (cell == Cell.UNLOADED) {
                return new Result(false, airBlocks, vegetationBlocks, Failure.UNLOADED_CHUNK);
            }
            if (cell == Cell.OUT_OF_BOUNDS) {
                return new Result(false, airBlocks, vegetationBlocks, Failure.OUT_OF_BOUNDS);
            }

            if (discovered.add(adjacent.asLong())) {
                pending.addLast(adjacent);
            }
        }

        if (pending.isEmpty()) {
            return new Result(false, 0, 0, Failure.NO_INTERIOR);
        }

        while (!pending.isEmpty()) {
            BlockPos current = pending.removeFirst();
            BlockState state = level.getBlockState(current);

            airBlocks++;
            if (isVegetation(state)) {
                vegetationBlocks++;
            }

            for (Direction direction : Direction.values()) {
                BlockPos neighbor = current.relative(direction);

                if (discovered.contains(neighbor.asLong())) {
                    continue;
                }

                Cell cell = inspect(level, neighbor);
                if (cell == Cell.WALL) {
                    continue;
                }
                if (cell == Cell.LEAK) {
                    return new Result(false, airBlocks, vegetationBlocks, Failure.LEAK);
                }
                if (cell == Cell.UNLOADED) {
                    return new Result(false, airBlocks, vegetationBlocks, Failure.UNLOADED_CHUNK);
                }
                if (cell == Cell.OUT_OF_BOUNDS) {
                    return new Result(false, airBlocks, vegetationBlocks, Failure.OUT_OF_BOUNDS);
                }

                discovered.add(neighbor.asLong());
                if (discovered.size() > MAX_ROOM_AIR_BLOCKS) {
                    return new Result(false, airBlocks, vegetationBlocks, Failure.TOO_LARGE);
                }
                pending.addLast(neighbor);
            }
        }

        return new Result(true, airBlocks, vegetationBlocks, Failure.NONE);
    }

    private static Cell inspect(Level level, BlockPos pos) {
        if (!level.isInWorldBounds(pos)) {
            return Cell.OUT_OF_BOUNDS;
        }
        if (!level.hasChunkAt(pos)) {
            return Cell.UNLOADED;
        }

        BlockState state = level.getBlockState(pos);
        if (state.isAir() || isVegetation(state)) {
            return Cell.INTERIOR;
        }

        if (Block.isShapeFullBlock(state.getCollisionShape(level, pos))) {
            return Cell.WALL;
        }

        return Cell.LEAK;
    }

    private static boolean isVegetation(BlockState state) {
        Block block = state.getBlock();
        return block instanceof VegetationBlock
                || block instanceof LeavesBlock
                || block == Blocks.MOSS_BLOCK
                || block == Blocks.MOSS_CARPET
                || block == Blocks.PALE_MOSS_BLOCK
                || block == Blocks.PALE_MOSS_CARPET;
    }

    private enum Cell {
        INTERIOR,
        WALL,
        LEAK,
        UNLOADED,
        OUT_OF_BOUNDS
    }

    public enum Failure {
        NONE,
        LEAK,
        UNLOADED_CHUNK,
        OUT_OF_BOUNDS,
        TOO_LARGE,
        NO_INTERIOR
    }

    public record Result(
            boolean sealed,
            int airBlocks,
            int vegetationBlocks,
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
