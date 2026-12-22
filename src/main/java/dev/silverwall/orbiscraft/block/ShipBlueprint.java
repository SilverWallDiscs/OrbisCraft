package dev.silverwall.orbiscraft.block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import dev.silverwall.orbiscraft.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

/**
 * Captures and duplicates a connected spacecraft, including block-entity data
 * and non-player entities. The source remains untouched.
 */
public final class ShipBlueprint {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final int MAX_COPIED_ENTITIES = 512;

    private ShipBlueprint() {
    }

    public static CopyResult copy(ServerLevel level, BlockPos pilotSeatPos, BlockPos targetAnchorPos) {
        CaptureResult capture = capture(level, pilotSeatPos);
        if (!capture.success()) {
            return CopyResult.failure(capture.failure());
        }

        ShipBlueprintData blueprint = capture.blueprint();
        BlockPos offset = targetAnchorPos.subtract(blueprint.sourceAnchor());
        List<Placement> placements = new ArrayList<>(blueprint.blocks().size());

        // Preflight every block destination before modifying the world.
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
            placements.add(new Placement(destination, block.state(), block.blockEntityData()));
        }

        // Also preflight every root/passenger location; never force-load chunks.
        for (BlueprintEntity entity : blueprint.entities()) {
            for (BlockPos relativePosition : entity.relativePositions()) {
                BlockPos destination = targetAnchorPos.offset(relativePosition);
                if (!level.isInWorldBounds(destination)) {
                    return CopyResult.failure(Failure.ENTITY_OUT_OF_BOUNDS);
                }
                if (!level.hasChunkAt(destination)) {
                    return CopyResult.failure(Failure.UNLOADED_CHUNK);
                }
            }
        }

        // Lower blocks first so multipart blocks such as doors can establish
        // their lower half before the upper half is placed.
        placements.sort(Comparator
                .comparingInt((Placement placement) -> placement.pos().getY())
                .thenComparingInt(placement -> placement.pos().getZ())
                .thenComparingInt(placement -> placement.pos().getX()));

        List<BlockPos> placedBlocks = new ArrayList<>(placements.size());
        List<Entity> spawnedRoots = new ArrayList<>(blueprint.entities().size());

        for (Placement placement : placements) {
            if (!level.setBlock(placement.pos(), placement.state(), Block.UPDATE_ALL)) {
                rollbackBlocks(level, placedBlocks);
                return CopyResult.failure(Failure.PLACEMENT_FAILED);
            }
            placedBlocks.add(placement.pos());
        }

        // Restore block entities only after all corresponding block states exist.
        int copiedBlockEntities = 0;
        try {
            for (Placement placement : placements) {
                if (placement.blockEntityData() == null) {
                    continue;
                }

                BlockEntity destinationEntity = level.getBlockEntity(placement.pos());
                if (destinationEntity == null) {
                    rollbackBlocks(level, placedBlocks);
                    return CopyResult.failure(Failure.BLOCK_ENTITY_RESTORE_FAILED);
                }

                destinationEntity.loadWithComponents(TagValueInput.create(
                        ProblemReporter.DISCARDING,
                        level.registryAccess(),
                        placement.blockEntityData()
                ));
                destinationEntity.setChanged();
                level.sendBlockUpdated(
                        placement.pos(),
                        placement.state(),
                        placement.state(),
                        Block.UPDATE_ALL
                );
                copiedBlockEntities++;
            }
        } catch (RuntimeException exception) {
            rollbackBlocks(level, placedBlocks);
            return CopyResult.failure(Failure.BLOCK_ENTITY_RESTORE_FAILED);
        }

        // Recreate each top-level entity once. Passengers are serialized with
        // the root and are shifted/regenerated by the recursive post-load hook.
        int copiedEntities = 0;
        for (BlueprintEntity snapshot : blueprint.entities()) {
            Entity clone;
            try {
                clone = net.minecraft.world.entity.EntityType.loadEntityRecursive(
                        TagValueInput.create(
                                ProblemReporter.DISCARDING,
                                level.registryAccess(),
                                snapshot.data()
                        ),
                        level,
                        EntitySpawnReason.COMMAND,
                        entity -> {
                            entity.setUUID(UUID.randomUUID());
                            entity.setPos(
                                    entity.getX() + offset.getX(),
                                    entity.getY() + offset.getY(),
                                    entity.getZ() + offset.getZ()
                            );
                            return entity;
                        }
                );
            } catch (RuntimeException exception) {
                rollbackEntities(spawnedRoots);
                rollbackBlocks(level, placedBlocks);
                return CopyResult.failure(Failure.ENTITY_LOAD_FAILED);
            }

            if (clone == null || !level.tryAddFreshEntityWithPassengers(clone)) {
                if (clone != null) {
                    discardEntityTree(clone);
                }
                rollbackEntities(spawnedRoots);
                rollbackBlocks(level, placedBlocks);
                return CopyResult.failure(Failure.ENTITY_LOAD_FAILED);
            }

            spawnedRoots.add(clone);
            copiedEntities += snapshot.entityCount();
        }

        return CopyResult.success(placements.size(), copiedBlockEntities, copiedEntities);
    }

    /**
     * Checks whether the complete connected ship can fit at a destination
     * anchor in another dimension. This method is read-only: it never places
     * blocks, spawns entities, or force-loads destination chunks.
     */
    public static DestinationCheck validateDestination(
            ServerLevel sourceLevel,
            BlockPos sourceAnchorPos,
            ServerLevel destinationLevel,
            BlockPos destinationAnchorPos
    ) {
        CaptureResult capture = captureFromAnchor(sourceLevel, sourceAnchorPos);
        if (!capture.success()) {
            return DestinationCheck.failure(capture.failure());
        }

        ShipBlueprintData blueprint = capture.blueprint();
        for (BlueprintBlock block : blueprint.blocks()) {
            BlockPos destination = destinationAnchorPos.offset(block.relativePos());
            if (!destinationLevel.isInWorldBounds(destination)) {
                return DestinationCheck.failure(Failure.TARGET_OUT_OF_BOUNDS);
            }
            if (!destinationLevel.hasChunkAt(destination)) {
                return DestinationCheck.failure(Failure.UNLOADED_CHUNK);
            }
            if (!destinationLevel.getBlockState(destination).isAir()) {
                return DestinationCheck.failure(Failure.TARGET_OCCUPIED);
            }
        }

        for (BlueprintEntity entity : blueprint.entities()) {
            for (BlockPos relativePosition : entity.relativePositions()) {
                BlockPos destination = destinationAnchorPos.offset(relativePosition);
                if (!destinationLevel.isInWorldBounds(destination)) {
                    return DestinationCheck.failure(Failure.ENTITY_OUT_OF_BOUNDS);
                }
                if (!destinationLevel.hasChunkAt(destination)) {
                    return DestinationCheck.failure(Failure.UNLOADED_CHUNK);
                }
            }
        }

        int blockEntities = (int) blueprint.blocks().stream()
                .filter(block -> block.blockEntityData() != null)
                .count();
        int entities = blueprint.entities().stream()
                .mapToInt(BlueprintEntity::entityCount)
                .sum();
        return DestinationCheck.success(blueprint.blocks().size(), blockEntities, entities);
    }

    private static CaptureResult capture(ServerLevel level, BlockPos pilotSeatPos) {
        if (!level.isInWorldBounds(pilotSeatPos)
                || !level.hasChunkAt(pilotSeatPos)
                || !level.getBlockState(pilotSeatPos).is(ModBlocks.PILOT_SEAT)) {
            return CaptureResult.failure(Failure.NO_PILOT_SEAT);
        }

        BlockPos anchorPos = null;
        BlockPos ignoredGroundPos = null;
        BlockPos belowSeat = pilotSeatPos.below();
        if (level.isInWorldBounds(belowSeat)
                && level.hasChunkAt(belowSeat)
                && level.getBlockState(belowSeat).is(ModBlocks.LAUNCH_PLATFORM)) {
            anchorPos = belowSeat.immutable();
            ignoredGroundPos = anchorPos.below().immutable();
        }

        return captureConnected(level, pilotSeatPos, anchorPos, ignoredGroundPos);
    }

    private static CaptureResult captureFromAnchor(ServerLevel level, BlockPos anchorPos) {
        if (!level.isInWorldBounds(anchorPos)
                || !level.hasChunkAt(anchorPos)
                || !level.getBlockState(anchorPos).is(ModBlocks.LAUNCH_PLATFORM)) {
            return CaptureResult.failure(Failure.NO_ANCHOR);
        }
        return captureConnected(level, anchorPos, anchorPos.immutable(), anchorPos.below().immutable());
    }

    private static CaptureResult captureConnected(
            ServerLevel level,
            BlockPos startPos,
            BlockPos initialAnchorPos,
            BlockPos initialIgnoredGroundPos
    ) {
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<Long> discovered = new HashSet<>();
        List<AbsoluteBlock> capturedBlocks = new ArrayList<>();

        BlockPos anchorPos = initialAnchorPos;
        BlockPos ignoredGroundPos = initialIgnoredGroundPos;

        pending.add(startPos.immutable());
        discovered.add(startPos.asLong());
        boolean hasPilotSeat = false;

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

            if (state.is(ModBlocks.PILOT_SEAT)) {
                hasPilotSeat = true;
            }
            if (anchorPos == null && state.is(ModBlocks.LAUNCH_PLATFORM)) {
                anchorPos = current.immutable();
                ignoredGroundPos = anchorPos.below().immutable();
            }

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
        if (!hasPilotSeat) {
            return CaptureResult.failure(Failure.NO_PILOT_SEAT);
        }

        BlockPos finalAnchorPos = anchorPos;
        BlockPos finalIgnoredGroundPos = ignoredGroundPos;
        List<BlueprintBlock> blocks = new ArrayList<>(capturedBlocks.size());
        for (AbsoluteBlock block : capturedBlocks) {
            if (block.pos().equals(finalIgnoredGroundPos)) {
                continue;
            }

            BlockEntity blockEntity = level.getBlockEntity(block.pos());
            CompoundTag blockEntityData = blockEntity == null
                    ? null
                    : blockEntity.saveWithoutMetadata(level.registryAccess());

            blocks.add(new BlueprintBlock(
                    block.pos().subtract(finalAnchorPos).immutable(),
                    block.state(),
                    blockEntityData
            ));
        }

        if (blocks.isEmpty()) {
            return CaptureResult.failure(Failure.NO_ANCHOR);
        }

        List<AbsoluteBlock> shipBlocks = capturedBlocks.stream()
                .filter(block -> !block.pos().equals(finalIgnoredGroundPos))
                .toList();
        List<BlueprintEntity> entities = captureEntities(level, shipBlocks, finalAnchorPos);
        if (entities == null) {
            return CaptureResult.failure(Failure.TOO_MANY_ENTITIES);
        }

        return CaptureResult.success(new ShipBlueprintData(
                List.copyOf(blocks),
                List.copyOf(entities),
                finalAnchorPos
        ));
    }

    private static List<BlueprintEntity> captureEntities(
            ServerLevel level,
            List<AbsoluteBlock> blocks,
            BlockPos anchorPos
    ) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;

        for (AbsoluteBlock block : blocks) {
            BlockPos pos = block.pos();
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }

        AABB shipBounds = new AABB(
                minX, minY, minZ,
                maxX + 1.0, maxY + 1.0, maxZ + 1.0
        );
        List<Entity> roots = level.getEntities(
                (Entity) null,
                shipBounds,
                entity -> !(entity instanceof Player)
                        && entity.getVehicle() == null
                        && entity.shouldBeSaved()
                        && entity.getSelfAndPassengers().noneMatch(passenger -> passenger instanceof Player)
        );

        List<BlueprintEntity> result = new ArrayList<>();
        int totalEntityCount = 0;

        for (Entity root : roots) {
            List<Entity> tree = root.getSelfAndPassengers().toList();
            if (tree.isEmpty()) {
                continue;
            }

            totalEntityCount += tree.size();
            if (totalEntityCount > MAX_COPIED_ENTITIES) {
                return null;
            }

            TagValueOutput output = TagValueOutput.createWithContext(
                    ProblemReporter.DISCARDING,
                    level.registryAccess()
            );
            if (!root.saveAsPassenger(output)) {
                totalEntityCount -= tree.size();
                continue;
            }

            List<BlockPos> relativePositions = tree.stream()
                    .map(entity -> entity.blockPosition().subtract(anchorPos).immutable())
                    .toList();

            result.add(new BlueprintEntity(
                    output.buildResult(),
                    relativePositions,
                    tree.size()
            ));
        }

        return result;
    }

    private static void rollbackBlocks(ServerLevel level, List<BlockPos> placedBlocks) {
        for (int i = placedBlocks.size() - 1; i >= 0; i--) {
            level.setBlock(
                    placedBlocks.get(i),
                    Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_ALL
            );
        }
    }

    private static void rollbackEntities(List<Entity> spawnedRoots) {
        for (Entity root : spawnedRoots) {
            discardEntityTree(root);
        }
    }

    private static void discardEntityTree(Entity root) {
        List<Entity> tree = root.getSelfAndPassengers().toList();
        for (Entity entity : tree) {
            entity.discard();
        }
    }

    private record AbsoluteBlock(BlockPos pos, BlockState state) {
    }

    private record BlueprintBlock(BlockPos relativePos, BlockState state, CompoundTag blockEntityData) {
    }

    private record BlueprintEntity(CompoundTag data, List<BlockPos> relativePositions, int entityCount) {
    }

    private record ShipBlueprintData(
            List<BlueprintBlock> blocks,
            List<BlueprintEntity> entities,
            BlockPos sourceAnchor
    ) {
    }

    private record Placement(BlockPos pos, BlockState state, CompoundTag blockEntityData) {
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

    public record DestinationCheck(
            Failure failure,
            int checkedBlocks,
            int checkedBlockEntities,
            int checkedEntities
    ) {
        public boolean success() {
            return failure == Failure.NONE;
        }

        private static DestinationCheck success(int blocks, int blockEntities, int entities) {
            return new DestinationCheck(Failure.NONE, blocks, blockEntities, entities);
        }

        private static DestinationCheck failure(Failure failure) {
            return new DestinationCheck(failure, 0, 0, 0);
        }
    }

    public record CopyResult(
            Failure failure,
            int copiedBlocks,
            int copiedBlockEntities,
            int copiedEntities
    ) {
        public boolean success() {
            return failure == Failure.NONE;
        }

        private static CopyResult success(int blocks, int blockEntities, int entities) {
            return new CopyResult(Failure.NONE, blocks, blockEntities, entities);
        }

        private static CopyResult failure(Failure failure) {
            return new CopyResult(failure, 0, 0, 0);
        }
    }

    public enum Failure {
        NONE,
        NO_PILOT_SEAT,
        NO_ANCHOR,
        UNLOADED_CHUNK,
        TOO_LARGE,
        TOO_MANY_ENTITIES,
        TARGET_OUT_OF_BOUNDS,
        TARGET_OCCUPIED,
        ENTITY_OUT_OF_BOUNDS,
        BLOCK_ENTITY_RESTORE_FAILED,
        ENTITY_LOAD_FAILED,
        PLACEMENT_FAILED
    }
}
