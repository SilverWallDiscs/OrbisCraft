package dev.silverwall.orbiscraft.block;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import dev.silverwall.orbiscraft.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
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

        if (result.sealed()) {
            Set<Long> roomInteriors = new HashSet<>(result.interiorPositions().size());
            for (BlockPos interiorPos : result.interiorPositions()) {
                long interiorKey = interiorPos.asLong();
                roomInteriors.add(interiorKey);
                tracking.oxygenatorsByInteriorPosition
                        .computeIfAbsent(interiorKey, ignored -> new HashSet<>())
                        .add(oxygenatorKey);
            }
            tracking.roomInteriorsByOxygenator.put(oxygenatorKey, roomInteriors);
        }

        for (long chunkKey : chunks) {
            tracking.oxygenatorsByChunk
                    .computeIfAbsent(chunkKey, ignored -> new HashSet<>())
                    .add(oxygenatorKey);
        }
    }

    /**
     * Checks whether a player position belonged to this oxygenator's last sealed room.
     * Read before a failed scan replaces the previous interior index.
     */
    public static boolean isPositionInTrackedRoom(Level level, BlockPos oxygenatorPos, BlockPos position) {
        if (level == null || oxygenatorPos == null || position == null || level.isClientSide()) {
            return false;
        }
        Tracking tracking = LEVELS.get(level);
        if (tracking == null) {
            return false;
        }
        Set<Long> interiors = tracking.roomInteriorsByOxygenator.get(oxygenatorPos.asLong());
        return interiors != null && interiors.contains(position.asLong());
    }

    /**
     * Checks whether a position is inside any sealed room with stored oxygen.
     * The position index makes this an inexpensive lookup rather than a flood-fill.
     */
    public static boolean isPositionInOxygenatedRoom(Level level, BlockPos position) {
        if (level == null || position == null || level.isClientSide()) {
            return false;
        }

        Tracking tracking = LEVELS.get(level);
        if (tracking == null) {
            return false;
        }

        Set<Long> oxygenators = tracking.oxygenatorsByInteriorPosition.get(position.asLong());
        if (oxygenators == null || oxygenators.isEmpty()) {
            return false;
        }

        for (long oxygenatorKey : oxygenators) {
            BlockPos oxygenatorPos = BlockPos.of(oxygenatorKey);
            if (!level.hasChunkAt(oxygenatorPos)) {
                continue;
            }

            if (level.getBlockEntity(oxygenatorPos) instanceof OxygenatorBlockEntity oxygenator
                    && oxygenator.hasBreathableOxygen()) {
                return true;
            }
        }

        return false;
    }

    /**
     * Plays the decompression effect once for this breach, at the broken wall block.
     * Called only after the room scan confirms that the breach actually reaches vacuum.
     */
    public static void playVacuumBreachSoundOnce(Level level, BlockPos breachPos) {
        if (level == null || breachPos == null || level.isClientSide()
                || !dev.silverwall.orbiscraft.survival.PlayerAirSystem.hasNoAtmosphere(level, breachPos)) {
            return;
        }

        Tracking tracking = LEVELS.get(level);
        if (tracking == null || !tracking.playedVacuumBreachSounds.add(breachPos.asLong())) {
            return;
        }

        level.playSound(null, breachPos, ModSounds.COMPRESSED_AIR_IN_VOID,
                SoundSource.BLOCKS, 1.0F, 1.0F);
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
        if (tracking.dependenciesByOxygenator.isEmpty() && tracking.roomInteriorsByOxygenator.isEmpty()) {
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
        if (nowSealing) {
            tracking.playedVacuumBreachSounds.remove(changedPos.asLong());
        }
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
        Set<Long> roomInteriors = tracking.roomInteriorsByOxygenator.remove(oxygenatorKey);
        tracking.boundaryWallsByOxygenator.remove(oxygenatorKey);

        if (roomInteriors != null) {
            for (long interiorKey : roomInteriors) {
                removeIndexEntry(tracking.oxygenatorsByInteriorPosition, interiorKey, oxygenatorKey);
            }
        }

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
        private final Map<Long, Set<Long>> roomInteriorsByOxygenator = new HashMap<>();
        private final Map<Long, Set<Long>> oxygenatorsByInteriorPosition = new HashMap<>();
        private final Set<Long> playedVacuumBreachSounds = new HashSet<>();
    }
}
