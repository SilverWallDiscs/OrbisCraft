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
import net.minecraft.world.level.ChunkPos;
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
    // Avoid spilling container contents or running intermediate shape updates
    // that detach signs and other attached blocks during an atomic structure move.
    private static final int SHIP_TRANSFER_BLOCK_UPDATE_FLAGS =
            Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

    private ShipBlueprint() {
    }

    public static CopyResult copy(ServerLevel level, BlockPos pilotSeatPos, BlockPos targetAnchorPos) {
        CaptureResult capture = capture(level, pilotSeatPos);
        if (!capture.success()) {
            return CopyResult.failure(capture.failure());
        }
        return copyCaptured(level, capture.blueprint(), targetAnchorPos).result();
    }

    /**
     * Checks whether the complete ship can be materialized at a vertical offset
     * without overwriting blocks or forcing any chunk to load.
     */
    public static Failure validateVerticalMove(ServerLevel level, BlockPos sourceAnchor, int height) {
        if (height <= 0) {
            return Failure.TARGET_OUT_OF_BOUNDS;
        }
        CaptureResult capture = captureFromAnchor(level, sourceAnchor);
        if (!capture.success()) {
            return capture.failure();
        }
        return validatePlacementArea(level, capture.blueprint(), sourceAnchor.above(height));
    }

    /**
     * Moves the live ship upward in one server-thread transaction after its
     * smooth visual ascent. The destination is fully restored first; only then
     * are source blocks and original entities removed.
     */
    public static CopyResult moveVertically(ServerLevel level, BlockPos sourceAnchor, int height) {
        if (height <= 0) {
            return CopyResult.failure(Failure.TARGET_OUT_OF_BOUNDS);
        }

        CaptureResult capture = captureFromAnchor(level, sourceAnchor);
        if (!capture.success()) {
            return CopyResult.failure(capture.failure());
        }

        ShipBlueprintData blueprint = capture.blueprint();
        BlockPos destinationAnchor = sourceAnchor.above(height);
        CopyExecution execution = copyCaptured(level, blueprint, destinationAnchor);
        if (!execution.result().success()) {
            return execution.result();
        }

        // Confirm the source is still the exact captured structure before
        // deleting anything. The server thread makes this check and move atomic.
        for (BlueprintBlock block : blueprint.blocks()) {
            BlockPos sourcePos = sourceAnchor.offset(block.relativePos());
            if (!level.hasChunkAt(sourcePos)
                    || !level.getBlockState(sourcePos).equals(block.state())) {
                rollbackEntities(execution.spawnedRoots());
                rollbackBlocks(level, execution.placedBlocks());
                return CopyResult.failure(Failure.PLACEMENT_FAILED);
            }
        }

        List<BlueprintBlock> sourceBlocks = new ArrayList<>(blueprint.blocks());
        sourceBlocks.sort(Comparator
                .comparingInt((BlueprintBlock block) -> sourceAnchor.getY() + block.relativePos().getY())
                .reversed());

        for (BlueprintBlock block : sourceBlocks) {
            BlockPos sourcePos = sourceAnchor.offset(block.relativePos());
            boolean removed = level.setBlock(sourcePos, Blocks.AIR.defaultBlockState(), SHIP_TRANSFER_BLOCK_UPDATE_FLAGS);
            if (!removed && !level.getBlockState(sourcePos).isAir()) {
                restoreBlueprint(level, blueprint);
                rollbackEntities(execution.spawnedRoots());
                rollbackBlocks(level, execution.placedBlocks());
                return CopyResult.failure(Failure.PLACEMENT_FAILED);
            }
        }

        // The new entity trees already exist with fresh UUIDs. Remove their
        // source trees only after every destination block and inventory loaded.
        for (BlueprintEntity entity : blueprint.entities()) {
            if (entity.entityIds().isEmpty()) {
                continue;
            }
            Entity originalRoot = level.getEntity(entity.entityIds().get(0));
            if (originalRoot != null) {
                discardEntityTree(originalRoot);
            }
        }

        return execution.result();
    }

    private static CopyExecution copyCaptured(
            ServerLevel level,
            ShipBlueprintData blueprint,
            BlockPos targetAnchorPos
    ) {
        Failure preflight = validatePlacementArea(level, blueprint, targetAnchorPos);
        if (preflight != Failure.NONE) {
            return CopyExecution.failure(preflight);
        }

        BlockPos offset = targetAnchorPos.subtract(blueprint.sourceAnchor());
        List<Placement> placements = new ArrayList<>(blueprint.blocks().size());
        for (BlueprintBlock block : blueprint.blocks()) {
            placements.add(new Placement(
                    targetAnchorPos.offset(block.relativePos()),
                    block.state(),
                    block.blockEntityData()
            ));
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
            if (!level.setBlock(placement.pos(), placement.state(), SHIP_TRANSFER_BLOCK_UPDATE_FLAGS)) {
                rollbackBlocks(level, placedBlocks);
                return CopyExecution.failure(Failure.PLACEMENT_FAILED);
            }
            placedBlocks.add(placement.pos());
        }

        int copiedBlockEntities = 0;
        try {
            for (Placement placement : placements) {
                if (placement.blockEntityData() == null) {
                    continue;
                }

                BlockEntity destinationEntity = level.getBlockEntity(placement.pos());
                if (destinationEntity == null) {
                    rollbackBlocks(level, placedBlocks);
                    return CopyExecution.failure(Failure.BLOCK_ENTITY_RESTORE_FAILED);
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
                        Block.UPDATE_CLIENTS
                );
                copiedBlockEntities++;
            }
        } catch (RuntimeException exception) {
            rollbackBlocks(level, placedBlocks);
            return CopyExecution.failure(Failure.BLOCK_ENTITY_RESTORE_FAILED);
        }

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
                return CopyExecution.failure(Failure.ENTITY_LOAD_FAILED);
            }

            if (clone == null || !level.tryAddFreshEntityWithPassengers(clone)) {
                if (clone != null) {
                    discardEntityTree(clone);
                }
                rollbackEntities(spawnedRoots);
                rollbackBlocks(level, placedBlocks);
                return CopyExecution.failure(Failure.ENTITY_LOAD_FAILED);
            }

            spawnedRoots.add(clone);
            copiedEntities += snapshot.entityCount();
        }

        return CopyExecution.success(
                CopyResult.success(placements.size(), copiedBlockEntities, copiedEntities),
                placedBlocks,
                spawnedRoots
        );
    }

    private static Failure validatePlacementArea(
            ServerLevel level,
            ShipBlueprintData blueprint,
            BlockPos targetAnchorPos
    ) {
        for (BlueprintBlock block : blueprint.blocks()) {
            BlockPos destination = targetAnchorPos.offset(block.relativePos());
            if (!level.isInWorldBounds(destination)) {
                return Failure.TARGET_OUT_OF_BOUNDS;
            }
            if (!level.hasChunkAt(destination)) {
                return Failure.UNLOADED_CHUNK;
            }
            if (!level.getBlockState(destination).isAir()) {
                return Failure.TARGET_OCCUPIED;
            }
        }

        for (BlueprintEntity entity : blueprint.entities()) {
            for (BlockPos relativePosition : entity.relativePositions()) {
                BlockPos destination = targetAnchorPos.offset(relativePosition);
                if (!level.isInWorldBounds(destination)) {
                    return Failure.ENTITY_OUT_OF_BOUNDS;
                }
                if (!level.hasChunkAt(destination)) {
                    return Failure.UNLOADED_CHUNK;
                }
            }
        }
        return Failure.NONE;
    }

    private static boolean restoreBlueprint(ServerLevel level, ShipBlueprintData blueprint) {
        List<Placement> placements = new ArrayList<>(blueprint.blocks().size());
        for (BlueprintBlock block : blueprint.blocks()) {
            placements.add(new Placement(
                    blueprint.sourceAnchor().offset(block.relativePos()),
                    block.state(),
                    block.blockEntityData()
            ));
        }
        placements.sort(Comparator
                .comparingInt((Placement placement) -> placement.pos().getY())
                .thenComparingInt(placement -> placement.pos().getZ())
                .thenComparingInt(placement -> placement.pos().getX()));

        boolean restored = true;
        for (Placement placement : placements) {
            if (!level.getBlockState(placement.pos()).equals(placement.state())
                    && !level.setBlock(placement.pos(), placement.state(), SHIP_TRANSFER_BLOCK_UPDATE_FLAGS)) {
                restored = false;
            }
        }

        for (Placement placement : placements) {
            if (placement.blockEntityData() == null) {
                continue;
            }
            BlockEntity blockEntity = level.getBlockEntity(placement.pos());
            if (blockEntity == null) {
                restored = false;
                continue;
            }
            try {
                blockEntity.loadWithComponents(TagValueInput.create(
                        ProblemReporter.DISCARDING,
                        level.registryAccess(),
                        placement.blockEntityData()
                ));
                blockEntity.setChanged();
            } catch (RuntimeException exception) {
                restored = false;
            }
        }
        return restored;
    }

    /**
     * Captures a ship from its launch anchor and returns the connected thrusters
     * used by the synchronized ignition sequence.
     */
    public static LaunchPlan prepareLaunch(ServerLevel sourceLevel, BlockPos sourceAnchorPos) {
        CaptureResult capture = captureFromAnchor(sourceLevel, sourceAnchorPos);
        if (!capture.success()) {
            return new LaunchPlan(capture.failure(), 0, List.of());
        }

        ShipBlueprintData blueprint = capture.blueprint();
        List<BlockPos> thrusters = blueprint.blocks().stream()
                .filter(block -> block.state().is(ModBlocks.THRUSTER))
                .map(block -> sourceAnchorPos.offset(block.relativePos()).immutable())
                .toList();

        if (thrusters.isEmpty()) {
            return new LaunchPlan(Failure.NO_THRUSTERS, blueprint.blocks().size(), List.of());
        }

        return new LaunchPlan(Failure.NONE, blueprint.blocks().size(), thrusters);
    }

    /**
     * Captures the connected ship as immutable block-state data for the client
     * replica. This method performs no world writes and never copies inventories.
     */
    public static ReplicaPlan prepareReplica(ServerLevel level, BlockPos sourceAnchorPos) {
        CaptureResult capture = captureFromAnchor(level, sourceAnchorPos);
        if (!capture.success()) {
            return new ReplicaPlan(capture.failure(), 0, List.of(), List.of(), "");
        }

        List<ReplicaBlock> blocks = capture.blueprint().blocks().stream()
                .map(block -> new ReplicaBlock(block.relativePos(), block.state()))
                .toList();
        List<UUID> entities = capture.blueprint().entities().stream()
                .flatMap(entity -> entity.entityIds().stream())
                .toList();
        return new ReplicaPlan(
                Failure.NONE,
                blocks.size(),
                blocks,
                entities,
                fingerprint(capture.blueprint())
        );
    }

    /**
     * Captures the complete ship while the player is near its source, then
     * calculates the exact destination chunks that must be prepared.
     */
    public static DestinationPlan prepareDestination(
            ServerLevel sourceLevel,
            BlockPos sourceAnchorPos,
            ServerLevel destinationLevel,
            BlockPos destinationAnchorPos
    ) {
        CaptureResult capture = captureFromAnchor(sourceLevel, sourceAnchorPos);
        if (!capture.success()) {
            Failure failure = capture.failure() == Failure.UNLOADED_CHUNK
                    ? Failure.SOURCE_UNLOADED_CHUNK
                    : capture.failure();
            return DestinationPlan.failure(failure);
        }

        ShipBlueprintData blueprint = capture.blueprint();
        Set<ChunkPos> requiredChunks = new HashSet<>();

        for (BlueprintBlock block : blueprint.blocks()) {
            BlockPos destination = destinationAnchorPos.offset(block.relativePos());
            if (!destinationLevel.isInWorldBounds(destination)) {
                return DestinationPlan.failure(Failure.TARGET_OUT_OF_BOUNDS);
            }
            requiredChunks.add(new ChunkPos(destination.getX() >> 4, destination.getZ() >> 4));
        }

        for (BlueprintEntity entity : blueprint.entities()) {
            for (BlockPos relativePosition : entity.relativePositions()) {
                BlockPos destination = destinationAnchorPos.offset(relativePosition);
                if (!destinationLevel.isInWorldBounds(destination)) {
                    return DestinationPlan.failure(Failure.ENTITY_OUT_OF_BOUNDS);
                }
                requiredChunks.add(new ChunkPos(destination.getX() >> 4, destination.getZ() >> 4));
            }
        }

        if (requiredChunks.size() > MAX_DESTINATION_CHUNKS) {
            return DestinationPlan.failure(Failure.DESTINATION_TOO_MANY_CHUNKS);
        }

        int blockEntities = (int) blueprint.blocks().stream()
                .filter(block -> block.blockEntityData() != null)
                .count();
        int entities = blueprint.entities().stream()
                .mapToInt(BlueprintEntity::entityCount)
                .sum();

        return DestinationPlan.success(
                blueprint,
                List.copyOf(requiredChunks),
                blockEntities,
                entities
        );
    }

    /**
     * Runs after the destination chunk tickets have completed. This method
     * only reads the destination and never places blocks or spawns entities.
     */
    public static DestinationCheck validateDestination(
            DestinationPlan plan,
            ServerLevel destinationLevel,
            BlockPos destinationAnchorPos
    ) {
        if (!plan.success()) {
            return DestinationCheck.failure(plan.failure());
        }

        ShipBlueprintData blueprint = plan.blueprint();
        for (BlueprintBlock block : blueprint.blocks()) {
            BlockPos destination = destinationAnchorPos.offset(block.relativePos());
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
                if (!destinationLevel.hasChunkAt(destination)) {
                    return DestinationCheck.failure(Failure.UNLOADED_CHUNK);
                }
            }
        }

        return DestinationCheck.success(
                blueprint.blocks().size(),
                plan.checkedBlockEntities(),
                plan.checkedEntities()
        );
    }

    private static final int MAX_DESTINATION_CHUNKS = 256;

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

            List<UUID> entityIds = tree.stream()
                    .map(Entity::getUUID)
                    .toList();

            result.add(new BlueprintEntity(
                    output.buildResult(),
                    relativePositions,
                    entityIds,
                    tree.size()
            ));
        }

        return result;
    }

    /**
     * Stable snapshot identity used to decide whether a persisted ascent can be
     * resumed after a restart. It includes block states, block-entity contents,
     * and serialized non-player entity trees, not just the visible block layout.
     */
    private static String fingerprint(ShipBlueprintData blueprint) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            List<BlueprintBlock> sortedBlocks = blueprint.blocks().stream()
                    .sorted(Comparator
                            .comparingInt((BlueprintBlock block) -> block.relativePos().getX())
                            .thenComparingInt(block -> block.relativePos().getY())
                            .thenComparingInt(block -> block.relativePos().getZ()))
                    .toList();

            for (BlueprintBlock block : sortedBlocks) {
                updateFingerprint(digest, block.relativePos().toString());
                updateFingerprint(digest, block.state().toString());
                updateFingerprint(digest, block.blockEntityData() == null
                        ? ""
                        : block.blockEntityData().toString());
            }

            List<BlueprintEntity> sortedEntities = blueprint.entities().stream()
                    .sorted(Comparator.comparing(entity -> entity.entityIds().isEmpty()
                            ? ""
                            : entity.entityIds().get(0).toString()))
                    .toList();
            for (BlueprintEntity entity : sortedEntities) {
                updateFingerprint(digest, entity.data().toString());
                updateFingerprint(digest, entity.relativePositions().toString());
                updateFingerprint(digest, entity.entityIds().toString());
            }

            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void updateFingerprint(java.security.MessageDigest digest, String value) {
        digest.update(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        digest.update((byte) 0);
    }

    private static void rollbackBlocks(ServerLevel level, List<BlockPos> placedBlocks) {
        for (int i = placedBlocks.size() - 1; i >= 0; i--) {
            level.setBlock(
                    placedBlocks.get(i),
                    Blocks.AIR.defaultBlockState(),
                    SHIP_TRANSFER_BLOCK_UPDATE_FLAGS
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

    private record CopyExecution(
            CopyResult result,
            List<BlockPos> placedBlocks,
            List<Entity> spawnedRoots
    ) {
        private static CopyExecution success(
                CopyResult result,
                List<BlockPos> placedBlocks,
                List<Entity> spawnedRoots
        ) {
            return new CopyExecution(
                    result,
                    List.copyOf(placedBlocks),
                    List.copyOf(spawnedRoots)
            );
        }

        private static CopyExecution failure(Failure failure) {
            return new CopyExecution(CopyResult.failure(failure), List.of(), List.of());
        }
    }

    private record AbsoluteBlock(BlockPos pos, BlockState state) {
    }

    private record BlueprintBlock(BlockPos relativePos, BlockState state, CompoundTag blockEntityData) {
    }

    private record BlueprintEntity(
            CompoundTag data,
            List<BlockPos> relativePositions,
            List<UUID> entityIds,
            int entityCount
    ) {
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

    public static final class DestinationPlan {
        private final Failure failure;
        private final ShipBlueprintData blueprint;
        private final List<ChunkPos> requiredChunks;
        private final int checkedBlockEntities;
        private final int checkedEntities;

        private DestinationPlan(
                Failure failure,
                ShipBlueprintData blueprint,
                List<ChunkPos> requiredChunks,
                int checkedBlockEntities,
                int checkedEntities
        ) {
            this.failure = failure;
            this.blueprint = blueprint;
            this.requiredChunks = requiredChunks;
            this.checkedBlockEntities = checkedBlockEntities;
            this.checkedEntities = checkedEntities;
        }

        public boolean success() {
            return failure == Failure.NONE && blueprint != null;
        }

        public Failure failure() {
            return failure;
        }

        public List<ChunkPos> requiredChunks() {
            return requiredChunks;
        }

        private ShipBlueprintData blueprint() {
            return blueprint;
        }

        private int checkedBlockEntities() {
            return checkedBlockEntities;
        }

        private int checkedEntities() {
            return checkedEntities;
        }

        private static DestinationPlan success(
                ShipBlueprintData blueprint,
                List<ChunkPos> requiredChunks,
                int blockEntities,
                int entities
        ) {
            return new DestinationPlan(
                    Failure.NONE,
                    blueprint,
                    requiredChunks,
                    blockEntities,
                    entities
            );
        }

        private static DestinationPlan failure(Failure failure) {
            return new DestinationPlan(failure, null, List.of(), 0, 0);
        }
    }

    public record ReplicaBlock(BlockPos relativePos, BlockState state) {
        public ReplicaBlock {
            relativePos = relativePos.immutable();
        }
    }

    public record ReplicaPlan(
            Failure failure,
            int connectedBlocks,
            List<ReplicaBlock> blocks,
            List<UUID> entities,
            String fingerprint
    ) {
        public boolean success() {
            return failure == Failure.NONE && !blocks.isEmpty();
        }
    }

    public record LaunchPlan(Failure failure, int connectedBlocks, List<BlockPos> thrusterPositions) {
        public boolean success() {
            return failure == Failure.NONE;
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
        NO_THRUSTERS,
        UNLOADED_CHUNK,
        SOURCE_UNLOADED_CHUNK,
        DESTINATION_TOO_MANY_CHUNKS,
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
