package dev.silverwall.orbiscraft.block;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Indexes the block positions and chunks inspected by each oxygenator scan.
 *
 * A world edit only invalidates oxygenators whose previous flood-fill inspected
 * that exact position. Chunk-load events also invalidate scans that stopped at
 * an unloaded chunk. The tracker stores no world data and is rebuilt naturally
 * as block entities load and scan their rooms.
 */
public final class RoomScanTracker {
    private static final Map<Level, Tracking> LEVELS = new WeakHashMap<>();

    private RoomScanTracker() {
    }

    public static void update(Level level, BlockPos oxygenatorPos, Set<BlockPos> checkedPositions) {
        if (level == null) {
            return;
        }

        Tracking tracking = LEVELS.computeIfAbsent(level, ignored -> new Tracking());
        long oxygenatorKey = oxygenatorPos.asLong();
        removeOxygenator(tracking, oxygenatorKey);

        Set<Long> dependencies = new HashSet<>(checkedPositions.size());
        Set<Long> chunks = new HashSet<>();
        for (BlockPos checkedPos : checkedPositions) {
            long dependencyKey = checkedPos.asLong();
            dependencies.add(dependencyKey);
            chunks.add(chunkKey(checkedPos));

            tracking.oxygenatorsByPosition
                    .computeIfAbsent(dependencyKey, ignored -> new HashSet<>())
                    .add(oxygenatorKey);
        }

        tracking.dependenciesByOxygenator.put(oxygenatorKey, dependencies);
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

    public static void onBlockChanged(Level level, BlockPos changedPos) {
        if (level == null) {
            return;
        }

        Tracking tracking = LEVELS.get(level);
        if (tracking == null) {
            return;
        }

        Set<Long> affected = tracking.oxygenatorsByPosition.get(changedPos.asLong());
        markAffected(level, affected);
    }

    public static void onChunkLoaded(Level level, LevelChunk chunk) {
        if (level == null || chunk == null) {
            return;
        }

        Tracking tracking = LEVELS.get(level);
        if (tracking == null) {
            return;
        }

        Set<Long> affected = tracking.oxygenatorsByChunk.get(chunk.getPos().toLong());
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
        private final Map<Long, Set<Long>> oxygenatorsByPosition = new HashMap<>();
        private final Map<Long, Set<Long>> oxygenatorsByChunk = new HashMap<>();
    }
}
