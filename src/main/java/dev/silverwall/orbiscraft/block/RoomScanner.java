package dev.silverwall.orbiscraft.block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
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
 * The result records interior cells, airtight boundary cells, inspected
 * dependencies and likely narrow openings. The tracker uses these sets to
 * invalidate room state and place leak particles at the actual breach.
 */
public final class RoomScanner {
    public static final int MAX_ROOM_AIR_BLOCKS = 4_096;
    public static final int AIR_BLOCKS_PER_REQUIRED_PLANT = 16;
    private static final int MAX_INITIAL_LEAK_CANDIDATES = 12;
    private static final Direction[] OPENING_AXES = {
            Direction.EAST,
            Direction.UP,
            Direction.SOUTH
    };

    private RoomScanner() {
    }

    public static Result scan(Level level, BlockPos oxygenatorPos) {
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<Long> discovered = new HashSet<>();
        List<BlockPos> interiorPositions = new ArrayList<>();
        Set<BlockPos> checkedPositions = new HashSet<>();
        Set<BlockPos> wallPositions = new HashSet<>();

        int airBlocks = 0;
        int vegetationBlocks = 0;

        for (Direction direction : Direction.values()) {
            BlockPos adjacent = oxygenatorPos.relative(direction);
            checkedPositions.add(adjacent.immutable());
            Cell cell = inspect(level, adjacent);

            if (cell == Cell.WALL) {
                wallPositions.add(adjacent.immutable());
                continue;
            }
            if (cell == Cell.UNLOADED) {
                return failure(level, airBlocks, vegetationBlocks, interiorPositions,
                        checkedPositions, wallPositions, Failure.UNLOADED_CHUNK);
            }
            if (cell == Cell.OUT_OF_BOUNDS) {
                return failure(level, airBlocks, vegetationBlocks, interiorPositions,
                        checkedPositions, wallPositions, Failure.OUT_OF_BOUNDS);
            }

            if (discovered.add(adjacent.asLong())) {
                pending.addLast(adjacent.immutable());
            }
        }

        if (pending.isEmpty()) {
            return failure(level, 0, 0, interiorPositions, checkedPositions,
                    wallPositions, Failure.NO_INTERIOR);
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
                    wallPositions.add(neighbor.immutable());
                    continue;
                }
                if (cell == Cell.UNLOADED) {
                    return failure(level, airBlocks, vegetationBlocks, interiorPositions,
                            checkedPositions, wallPositions, Failure.UNLOADED_CHUNK);
                }
                if (cell == Cell.OUT_OF_BOUNDS) {
                    return failure(level, airBlocks, vegetationBlocks, interiorPositions,
                            checkedPositions, wallPositions, Failure.OUT_OF_BOUNDS);
                }

                discovered.add(neighbor.asLong());
                if (discovered.size() > MAX_ROOM_AIR_BLOCKS) {
                    return failure(level, airBlocks, vegetationBlocks, interiorPositions,
                            checkedPositions, wallPositions, Failure.TOO_LARGE);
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
                Set.copyOf(wallPositions),
                List.of(),
                Failure.NONE
        );
    }

    private static Result failure(
            Level level,
            int airBlocks,
            int vegetationBlocks,
            List<BlockPos> interiorPositions,
            Set<BlockPos> checkedPositions,
            Set<BlockPos> wallPositions,
            Failure failure
    ) {
        List<BlockPos> leakPositions = failure == Failure.TOO_LARGE
                ? findNarrowOpenings(level, interiorPositions)
                : List.of();

        return new Result(
                false,
                airBlocks,
                vegetationBlocks,
                List.copyOf(interiorPositions),
                Set.copyOf(checkedPositions),
                Set.copyOf(wallPositions),
                leakPositions,
                failure
        );
    }

    /**
     * Finds openings in an otherwise airtight wall when an oxygenator is
     * first placed in an already leaking room. A normal interior corner is
     * not an opening: for a one-block breach, all four cells around the
     * passage axis must be airtight. Open OrbisCraft sealed doors are handled
     * explicitly because their two-block opening is larger than one cell.
     */
    private static List<BlockPos> findNarrowOpenings(Level level, List<BlockPos> interiorPositions) {
        List<LeakCandidate> candidates = new ArrayList<>();

        for (BlockPos pos : interiorPositions) {
            BlockState state = level.getBlockState(pos);
            if (isLeakOpening(level, pos, state)) {
                candidates.add(new LeakCandidate(pos.immutable(), 4));
            }
        }

        candidates.sort(Comparator.comparingInt(LeakCandidate::solidNeighbors).reversed());
        return candidates.stream()
                .limit(MAX_INITIAL_LEAK_CANDIDATES)
                .map(LeakCandidate::pos)
                .toList();
    }

    /**
     * Checks whether this exact passable cell is a real wall opening rather
     * than ordinary room air. The same predicate is used both for the initial
     * scan and for later block-change events, preventing interior blocks from
     * being promoted to leak sources while another breach is already open.
     */
    public static boolean isLeakOpening(Level level, BlockPos pos, BlockState state) {
        if (isVegetation(state) || isSealingWall(level, pos, state)) {
            return false;
        }

        // The two halves of an open OrbisCraft sealed door form one intentional opening.
        if (state.is(ModBlocks.SEALED_DOOR)) {
            return state.getValue(DoorBlock.OPEN);
        }

        return hasAirtightOpeningFrame(level, pos);
    }

    /**
     * A pre-existing one-cell leak must pass through a wall plane: the two
     * cells along the passage axis are open and all four cells tangent to
     * that axis are airtight. This deliberately rejects floor/wall corners,
     * where a loose count of three solid neighbours produced false particles.
     */
    private static boolean hasAirtightOpeningFrame(Level level, BlockPos pos) {
        for (Direction passage : OPENING_AXES) {
            if (!isPassableAt(level, pos.relative(passage))
                    || !isPassableAt(level, pos.relative(passage.getOpposite()))) {
                continue;
            }

            boolean airtightFrame = true;
            for (Direction tangent : Direction.values()) {
                if (tangent.getAxis() == passage.getAxis()) {
                    continue;
                }
                if (!isSealingAt(level, pos.relative(tangent))) {
                    airtightFrame = false;
                    break;
                }
            }

            if (airtightFrame) {
                return true;
            }
        }

        return false;
    }

    private static boolean isSealingAt(Level level, BlockPos pos) {
        return level.isInWorldBounds(pos)
                && level.hasChunkAt(pos)
                && isSealingWall(level, pos, level.getBlockState(pos));
    }

    private static boolean isPassableAt(Level level, BlockPos pos) {
        return level.isInWorldBounds(pos)
                && level.hasChunkAt(pos)
                && !isSealingWall(level, pos, level.getBlockState(pos));
    }

    /**
     * Whether a block state forms an airtight face for OrbisCraft rooms.
     */
    public static boolean isSealingWall(Level level, BlockPos pos, BlockState state) {
        if (isVegetation(state)) {
            return false;
        }

        // The sealed door's thin panel is airtight only while closed.
        if (state.is(ModBlocks.SEALED_DOOR)) {
            return !state.getValue(DoorBlock.OPEN);
        }

        return Block.isShapeFullBlock(state.getCollisionShape(level, pos));
    }

    private static Cell inspect(Level level, BlockPos pos) {
        if (!level.isInWorldBounds(pos)) {
            return Cell.OUT_OF_BOUNDS;
        }
        if (!level.hasChunkAt(pos)) {
            return Cell.UNLOADED;
        }

        BlockState state = level.getBlockState(pos);
        return isSealingWall(level, pos, state) ? Cell.WALL : Cell.INTERIOR;
    }

    private static boolean isVegetation(BlockState state) {
        return state.is(ModBlockTags.OXYGEN_PRODUCING_VEGETATION);
    }

    private record LeakCandidate(BlockPos pos, int solidNeighbors) {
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
            Set<BlockPos> wallPositions,
            List<BlockPos> leakPositions,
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
