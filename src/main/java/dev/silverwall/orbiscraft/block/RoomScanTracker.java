package dev.silverwall.orbiscraft.block;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Indexes the block positions inspected by each oxygenator room scan.
 *
 * A world edit only invalidates oxygenators whose previous flood-fill inspected
 * that exact position. The tracker also remembers which dependencies were
 * airtight walls, so a wall that becomes passable can be identified as the
 * exact location where oxygen escapes.
 */
public final class RoomScanTracker {
    private static final Map<Level, Tracking> LEVELS = new WeakHashMap<>();

    private RoomScanTracker() {
    }

    public static void update(Level level, BlockPos oxygenatorPos, RoomScanner.Result result) {
        if (level == null || result == null) {
            return;
        }

        Tracking tracking = LEVELS.computeIfAbsent(level, ignored -> new Tracking());
        long oxygenatorKey = oxygenatorPos.asLong();
        removeOxygenator(tracking, oxygenatorKey);

        Set<Long> dependencies = new HashSet<>(result.checkedPositions().size());
        Set<Long> walls = new HashSet<>(result.wallPositions().size());
        Set<Long> chunks = new HashSet<>();

        for (BlockPos checkedPos : result.checkedPositions()) {
            long dependencyKey = checkedPos.asLong();
            dependencies.add(dependencyKey);
            chunks.add(chunkKey(checkedPos));

            tracking.oxygenatorsByPosition
                    .computeIfAbsent(dependencyKey, ignored -> new HashSet<>())
                    .add(oxygenatorKey);
        }

        for (BlockPos wallPos : result.wallPositions()) {
            walls.add(wallPos.asLong());
        }

        tracking.dependenciesByOxygenator.put(oxygenatorKey, dependencies);
        tracking.boundaryWallsByOxygenator.put(oxygenatorKey, walls);

        for (long chunkKey : chunks) {
            tracking.oxygenatorsByChunk
                    .computeIfAbsent(chunkKey, ignored -> new HashSet<>())
                    .add(oxygenatorKey);
        }
    }

    public static void unregister(Level level, BlockPos oxygenatorPos) {
        if (level == null) {
            return;
        }

        Tracking tracking = LEVELS.get(level);
        if (tracking == null) {
            return;
        }

        removeOxygenator(tracking, oxygenatorPos.asLong());
        if (tracking.dependenciesByOxygenator.isEmpty()) {
            LEVELS.remove(level);
        }
    }

    public static void onBlockChanged(Level level, BlockPos changedPos, BlockState newState) {
        if (level == null || changedPos == null || newState == null) {
            return;
        }

        Tracking tracking = LEVELS.get(level);
        if (tracking == null) {
            return;
        }

        Set<Long> affected = tracking.oxygenatorsByPosition.get(changedPos.asLong());
        if (affected == null || affected.isEmpty()) {
            return;
        }

        boolean nowSealing = RoomScanner.isSealingWall(level, changedPos, newState);
        for (long oxygenatorKey : affected) {
            if (level.getBlockEntity(BlockPos.of(oxygenatorKey)) instanceof OxygenatorBlockEntity oxygenator) {
                boolean wasBoundaryWall = tracking.boundaryWallsByOxygenator
                        .getOrDefault(oxygenatorKey, Set.of())
                        .contains(changedPos.asLong());
                oxygenator.onRoomDependencyChanged(changedPos, newState, wasBoundaryWall, nowSealing);
            }
        }
    }

    public static void onChunkLoaded(Level level, LevelChunk chunk) {
        if (level == null || chunk == null) {
            return;
        }

        Tracking tracking = LEVELS.get(level);
        if (tracking == null) {
            return;
        }

        Set<Long> affected = tracking.oxygenatorsByChunk.get(chunk.getPos().pack());
        markAffected(level, affected);
    }

    private static void markAffected(Level level, Set<Long> oxygenatorPositions) {
        if (oxygenatorPositions == null || oxygenatorPositions.isEmpty()) {
            return;
        }

        for (long oxygenatorKey : oxygenatorPositions) {
            if (level.getBlockEntity(BlockPos.of(oxygenatorKey)) instanceof OxygenatorBlockEntity oxygenator) {
                oxygenator.markRoomScanDirty();
            }
        }
    }

    private static void removeOxygenator(Tracking tracking, long oxygenatorKey) {
        Set<Long> dependencies = tracking.dependenciesByOxygenator.remove(oxygenatorKey);
        tracking.boundaryWallsByOxygenator.remove(oxygenatorKey);
        if (dependencies == null) {
            return;
        }

        Set<Long> chunks = new HashSet<>();
        for (long dependencyKey : dependencies) {
            removeIndexEntry(tracking.oxygenatorsByPosition, dependencyKey, oxygenatorKey);
            chunks.add(chunkKey(BlockPos.of(dependencyKey)));
        }

        for (long chunkKey : chunks) {
            removeIndexEntry(tracking.oxygenatorsByChunk, chunkKey, oxygenatorKey);
        }
    }

    private static void removeIndexEntry(Map<Long, Set<Long>> index, long key, long oxygenatorKey) {
        Set<Long> oxygenators = index.get(key);
        if (oxygenators == null) {
            return;
        }

        oxygenators.remove(oxygenatorKey);
        if (oxygenators.isEmpty()) {
            index.remove(key);
        }
    }

    private static long chunkKey(BlockPos pos) {
        long chunkX = pos.getX() >> 4;
        long chunkZ = pos.getZ() >> 4;
        return (chunkX & 0xFFFFFFFFL) | ((chunkZ & 0xFFFFFFFFL) << 32);
    }

    private static final class Tracking {
        private final Map<Long, Set<Long>> dependenciesByOxygenator = new HashMap<>();
        private final Map<Long, Set<Long>> boundaryWallsByOxygenator = new HashMap<>();
        private final Map<Long, Set<Long>> oxygenatorsByPosition = new HashMap<>();
        private final Map<Long, Set<Long>> oxygenatorsByChunk = new HashMap<>();
    }
}
