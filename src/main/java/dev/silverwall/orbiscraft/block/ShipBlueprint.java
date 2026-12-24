package dev.silverwall.orbiscraft.block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.WeakHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.mixin.EntityStorageAccessor;
import dev.silverwall.orbiscraft.mixin.ChunkMapAccessor;
import dev.silverwall.orbiscraft.mixin.PersistentEntitySectionManagerAccessor;
import dev.silverwall.orbiscraft.mixin.ServerChunkCacheAccessor;
import dev.silverwall.orbiscraft.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityPersistentStorage;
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
    private static final TicketType MATERIALIZATION_RECOVERY_TICKET =
            new TicketType(12000L, TicketType.FLAG_LOADING);
    private static final Map<MinecraftServer, RecoveryTicketState> RECOVERY_TICKETS =
            new WeakHashMap<>();
    private static final Map<MinecraftServer, Boolean> ASYNC_RECOVERY_PENDING = new WeakHashMap<>();
    private static final Map<MinecraftServer, Boolean> ASYNC_TRANSFER_PENDING = new WeakHashMap<>();
    private static final Map<MinecraftServer, MaterializationRecovery> COMPLETED_RECOVERIES = new WeakHashMap<>();
    private static final Map<MinecraftServer, Long> RECOVERY_RETRY_AT = new WeakHashMap<>();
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
        Failure destinationFailure = validatePlacementArea(level, blueprint, destinationAnchor);
        if (destinationFailure != Failure.NONE) {
            return CopyResult.failure(destinationFailure);
        }

        MinecraftServer server = level.getServer();
        ShipMaterializationSavedData journal = ShipMaterializationSavedData.get(server);
        if (journal.isActive()) {
            return CopyResult.failure(Failure.PLACEMENT_FAILED);
        }

        List<BlockPos> relativePositions = blueprint.blocks().stream()
                .map(BlueprintBlock::relativePos)
                .toList();
        List<BlockPos> relativeEntityPositions = collectRelativeEntityPositions(blueprint);
        List<String> stateKeys = blueprint.blocks().stream()
                .map(block -> block.state().toString())
                .toList();
        List<UUID> sourceEntityIds = blueprint.entities().stream()
                .flatMap(entity -> entity.entityIds().stream())
                .toList();
        int copiedBlockEntities = (int) blueprint.blocks().stream()
                .filter(block -> block.blockEntityData() != null)
                .count();
        int copiedEntities = blueprint.entities().stream()
                .mapToInt(BlueprintEntity::entityCount)
                .sum();

        if (!journal.begin(
                level.dimension().identifier().toString(),
                level.dimension().identifier().toString(),
                sourceAnchor,
                destinationAnchor,
                relativePositions,
                relativeEntityPositions,
                stateKeys,
                sourceEntityIds,
                blockFingerprint(blueprint),
                copiedBlockEntities,
                copiedEntities
        )) {
            return CopyResult.failure(Failure.PLACEMENT_FAILED);
        }

        // The write-ahead journal must reach disk before any destination block changes.
        server.getDataStorage().saveAndJoin();

        BlockCopyExecution blockCopy = copyBlocksCaptured(level, blueprint, destinationAnchor);
        if (!blockCopy.result().success()) {
            if (!rollbackMaterialization(level, journal)) {
                return CopyResult.failure(Failure.PLACEMENT_FAILED);
            }
            journal.clear();
            server.getDataStorage().saveAndJoin();
            return blockCopy.result();
        }

        // Persist the complete destination block layout before beginning entity cloning.
        level.getChunkSource().save(true);
        List<UUID> destinationEntityIds = blueprint.entities().stream()
                .flatMap(entity -> entity.entityIds().stream())
                .map(ignored -> UUID.randomUUID())
                .toList();
        journal.beginCloningEntities(destinationEntityIds);
        server.getDataStorage().saveAndJoin();

        EntityCopyExecution entityCopy = copyEntitiesCaptured(
                level,
                blueprint,
                destinationAnchor,
                destinationEntityIds
        );
        if (!entityCopy.result().success()) {
            if (!rollbackMaterialization(level, journal)) {
                return CopyResult.failure(Failure.PLACEMENT_FAILED);
            }
            journal.clear();
            level.getChunkSource().save(true);
            server.getDataStorage().saveAndJoin();
            return entityCopy.result();
        }

        // The destination, including every new entity UUID, is durable before the
        // journal permits deletion of the original ship.
        level.getChunkSource().save(true);
        journal.markCommitting();
        server.getDataStorage().saveAndJoin();

        int movedBlockCount = journal.blockCount();
        int movedBlockEntityCount = journal.blockEntityCount();
        int movedEntityCount = journal.entityCount();
        if (!completeMaterialization(level, level, journal)) {
            return CopyResult.failure(Failure.PLACEMENT_FAILED);
        }

        return CopyResult.success(
                movedBlockCount,
                movedBlockEntityCount,
                movedEntityCount
        );
    }

    /**
     * Moves a ship between dimensions using the same durable write-ahead
     * materialization journal as a vertical landing. The destination is fully
     * written and flushed before any original block or entity is removed.
     */
    public static CompletableFuture<CopyResult> moveAcrossDimensions(
            ServerLevel sourceLevel,
            BlockPos sourceAnchor,
            ServerLevel destinationLevel,
            BlockPos destinationAnchor
    ) {
        long transferStartedAt = System.nanoTime();
        OrbisCraft.LOGGER.info(
                "Ship transfer transaction: capturing source {} at {} for destination {} at {}.",
                sourceLevel.dimension().identifier(),
                sourceAnchor,
                destinationLevel.dimension().identifier(),
                destinationAnchor
        );
        if (sourceLevel == destinationLevel) {
            return CompletableFuture.completedFuture(CopyResult.failure(Failure.PLACEMENT_FAILED));
        }

        CaptureResult capture = captureFromAnchor(sourceLevel, sourceAnchor);
        if (!capture.success()) {
            OrbisCraft.LOGGER.warn("Ship transfer transaction: source capture failed: {}", capture.failure());
            return CompletableFuture.completedFuture(CopyResult.failure(capture.failure()));
        }

        ShipBlueprintData blueprint = capture.blueprint();
        OrbisCraft.LOGGER.info(
                "Ship transfer transaction: captured {} blocks and {} non-player entities in {} ms.",
                blueprint.blocks().size(),
                blueprint.entities().stream().mapToInt(BlueprintEntity::entityCount).sum(),
                (System.nanoTime() - transferStartedAt) / 1_000_000L
        );
        long validationStartedAt = System.nanoTime();
        Failure destinationFailure = validatePlacementArea(
                destinationLevel,
                blueprint,
                destinationAnchor
        );
        OrbisCraft.LOGGER.info(
                "Ship transfer transaction: destination footprint validation finished in {} ms ({}).",
                (System.nanoTime() - validationStartedAt) / 1_000_000L,
                destinationFailure
        );
        if (destinationFailure != Failure.NONE) {
            return CompletableFuture.completedFuture(CopyResult.failure(destinationFailure));
        }

        MinecraftServer server = sourceLevel.getServer();
        ShipMaterializationSavedData journal = ShipMaterializationSavedData.get(server);
        if (journal.isActive()) {
            return CompletableFuture.completedFuture(CopyResult.failure(Failure.PLACEMENT_FAILED));
        }

        List<BlockPos> relativePositions = blueprint.blocks().stream()
                .map(BlueprintBlock::relativePos)
                .toList();
        List<BlockPos> relativeEntityPositions = collectRelativeEntityPositions(blueprint);
        Set<ChunkPos> sourceChunkPositions = collectBlockChunkPositions(sourceAnchor, relativePositions);
        Set<ChunkPos> destinationChunkPositions = collectBlockChunkPositions(destinationAnchor, relativePositions);
        List<String> stateKeys = blueprint.blocks().stream()
                .map(block -> block.state().toString())
                .toList();
        List<UUID> sourceEntityIds = blueprint.entities().stream()
                .flatMap(entity -> entity.entityIds().stream())
                .toList();
        int copiedBlockEntities = (int) blueprint.blocks().stream()
                .filter(block -> block.blockEntityData() != null)
                .count();
        int copiedEntities = blueprint.entities().stream()
                .mapToInt(BlueprintEntity::entityCount)
                .sum();

        if (!journal.begin(
                sourceLevel.dimension().identifier().toString(),
                destinationLevel.dimension().identifier().toString(),
                sourceAnchor,
                destinationAnchor,
                relativePositions,
                relativeEntityPositions,
                stateKeys,
                sourceEntityIds,
                blockFingerprint(blueprint),
                copiedBlockEntities,
                copiedEntities
        )) {
            return CompletableFuture.completedFuture(CopyResult.failure(Failure.PLACEMENT_FAILED));
        }

        // Store the recovery point before the first destination write.
        OrbisCraft.LOGGER.info("Ship transfer transaction: persisting initial write-ahead journal.");
        long persistenceStartedAt = System.nanoTime();
        server.getDataStorage().saveAndJoin();
        OrbisCraft.LOGGER.info(
                "Ship transfer transaction: initial journal persisted in {} ms.",
                (System.nanoTime() - persistenceStartedAt) / 1_000_000L
        );

        long blockCopyStartedAt = System.nanoTime();
        BlockCopyExecution blockCopy = copyBlocksCaptured(
                destinationLevel,
                blueprint,
                destinationAnchor
        );
        if (!blockCopy.result().success()) {
            OrbisCraft.LOGGER.error("Ship transfer transaction: destination block copy failed: {}",
                    blockCopy.result().failure());
            return rollbackAndPersistAsync(
                    server, destinationLevel, journal, destinationChunkPositions, blockCopy.result()
            );
        }

        OrbisCraft.LOGGER.info(
                "Ship transfer transaction: placed {} destination blocks and restored {} block entities in {} ms.",
                blockCopy.result().copiedBlocks(),
                blockCopy.result().copiedBlockEntities(),
                (System.nanoTime() - blockCopyStartedAt) / 1_000_000L
        );
        List<UUID> destinationEntityIds = blueprint.entities().stream()
                .flatMap(entity -> entity.entityIds().stream())
                .map(ignored -> UUID.randomUUID())
                .toList();
        journal.beginCloningEntities(destinationEntityIds);
        OrbisCraft.LOGGER.info(
                "Ship transfer transaction: persisting {} destination entity UUIDs.",
                destinationEntityIds.size()
        );
        persistenceStartedAt = System.nanoTime();
        server.getDataStorage().saveAndJoin();
        OrbisCraft.LOGGER.info(
                "Ship transfer transaction: entity journal persisted in {} ms.",
                (System.nanoTime() - persistenceStartedAt) / 1_000_000L
        );

        long entityCopyStartedAt = System.nanoTime();
        EntityCopyExecution entityCopy = copyEntitiesCaptured(
                destinationLevel,
                blueprint,
                destinationAnchor,
                destinationEntityIds
        );
        if (!entityCopy.result().success()) {
            OrbisCraft.LOGGER.error("Ship transfer transaction: entity copy failed: {}",
                    entityCopy.result().failure());
            return rollbackAndPersistAsync(
                    server, destinationLevel, journal, destinationChunkPositions, entityCopy.result()
            );
        }

        OrbisCraft.LOGGER.info(
                "Ship transfer transaction: copied {} non-player entities in {} ms.",
                entityCopy.result().copiedEntities(),
                (System.nanoTime() - entityCopyStartedAt) / 1_000_000L
        );

        CompletableFuture<CopyResult> transfer = new CompletableFuture<>();
        ASYNC_TRANSFER_PENDING.put(server, true);
        OrbisCraft.LOGGER.info(
                "Ship transfer transaction: scheduling non-blocking destination chunk and entity writes."
        );
        long destinationSaveStartedAt = System.nanoTime();
        flushLevelAsync(destinationLevel, destinationChunkPositions).whenComplete((ignored, destinationError) ->
                server.execute(() -> {
                    try {
                        if (destinationError != null) {
                            OrbisCraft.LOGGER.error(
                                    "Ship transfer transaction: asynchronous destination save failed after {} ms; rolling back while the source is still intact.",
                                    (System.nanoTime() - destinationSaveStartedAt) / 1_000_000L,
                                    destinationError
                            );
                            rollbackAndPersistAsync(
                                    server,
                                    destinationLevel,
                                    journal,
                                    destinationChunkPositions,
                                    CopyResult.failure(Failure.PLACEMENT_FAILED)
                            ).whenComplete((rollbackResult, rollbackError) -> {
                                if (rollbackError != null) {
                                    transfer.completeExceptionally(rollbackError);
                                } else {
                                    transfer.complete(rollbackResult);
                                }
                            });
                            return;
                        }

                        OrbisCraft.LOGGER.info(
                                "Ship transfer transaction: destination chunk and entity writes completed in {} ms.",
                                (System.nanoTime() - destinationSaveStartedAt) / 1_000_000L
                        );

                        // The journal may permit source removal only after the destination
                        // region files and the entity region files have both reached disk.
                        journal.markCommitting();
                        OrbisCraft.LOGGER.info("Ship transfer transaction: persisting commit marker.");
                        long commitJournalStartedAt = System.nanoTime();
                        server.getDataStorage().saveAndJoin();
                        OrbisCraft.LOGGER.info(
                                "Ship transfer transaction: commit marker persisted in {} ms.",
                                (System.nanoTime() - commitJournalStartedAt) / 1_000_000L
                        );

                        if (!verifyAndRemoveSource(sourceLevel, destinationLevel, journal)) {
                            OrbisCraft.LOGGER.error(
                                    "Ship transfer transaction: destination verification or source removal failed; journal retained for recovery."
                            );
                            transfer.complete(CopyResult.failure(Failure.PLACEMENT_FAILED));
                            return;
                        }

                        long sourceSaveStartedAt = System.nanoTime();
                        OrbisCraft.LOGGER.info(
                                "Ship transfer transaction: scheduling non-blocking source chunk and entity writes."
                        );
                        flushLevelAsync(sourceLevel, sourceChunkPositions).whenComplete((sourceIgnored, sourceError) ->
                                server.execute(() -> {
                                    if (sourceError != null) {
                                        OrbisCraft.LOGGER.error(
                                                "Ship transfer transaction: asynchronous source save failed; commit journal retained for restart recovery.",
                                                sourceError
                                        );
                                        ASYNC_TRANSFER_PENDING.remove(server);
                                        transfer.complete(CopyResult.failure(Failure.PLACEMENT_FAILED));
                                        return;
                                    }
                                    OrbisCraft.LOGGER.info(
                                            "Ship transfer transaction: source chunk and entity writes completed in {} ms.",
                                            (System.nanoTime() - sourceSaveStartedAt) / 1_000_000L
                                    );
                                    ASYNC_TRANSFER_PENDING.remove(server);
                                    transfer.complete(CopyResult.success(
                                            relativePositions.size(),
                                            copiedBlockEntities,
                                            copiedEntities
                                    ));
                                }));
                    } catch (RuntimeException exception) {
                        OrbisCraft.LOGGER.error(
                                "Ship transfer transaction: failed while advancing the asynchronous commit.",
                                exception
                        );
                        ASYNC_TRANSFER_PENDING.remove(server);
                        transfer.complete(CopyResult.failure(Failure.PLACEMENT_FAILED));
                    }
                }));
        return transfer;
    }

    /**
     * Schedules current chunk and persistent-entity snapshots on the server
     * thread, then returns a future completed by the underlying region writers.
     * No server thread waits for storage I/O.
     */
    private static CompletableFuture<Void> flushLevelAsync(
            ServerLevel level,
            Set<ChunkPos> changedBlockChunks
    ) {
        try {
            var chunkMap = ((ServerChunkCacheAccessor) (Object) level.getChunkSource())
                    .orbiscraft$getChunkMap();
            ChunkMapAccessor chunkMapInvoker = (ChunkMapAccessor) (Object) chunkMap;

            // Queue only the chunks that the transaction changed. save(true) and
            // save(false) iterate the entire accessible chunk set of the dimension.
            for (ChunkPos pos : changedBlockChunks) {
                var chunk = level.getChunkSource().getChunkNow(pos.x(), pos.z());
                if (chunk == null) {
                    throw new IllegalStateException(
                            "A ship-transfer chunk became unavailable before it could be saved: " + pos
                    );
                }
                boolean scheduled = chunkMapInvoker.orbiscraft$saveChunk(chunk);
                if (!scheduled && chunk.isUnsaved()) {
                    throw new IllegalStateException(
                            "Minecraft refused to schedule a dirty ship-transfer chunk: " + pos
                    );
                }
            }

            level.getEntityManager().autoSave();
            EntityPersistentStorage<Entity> persistentEntityStorage =
                    ((PersistentEntitySectionManagerAccessor) (Object) level.getEntityManager())
                            .orbiscraft$getPermanentStorage();
            var entityStorage = ((EntityStorageAccessor) (Object) persistentEntityStorage)
                    .orbiscraft$getSimpleRegionStorage();

            return CompletableFuture.allOf(
                    chunkMap.synchronize(true),
                    entityStorage.synchronize(true)
            );
        } catch (RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    private static Set<ChunkPos> collectBlockChunkPositions(
            BlockPos anchor,
            List<BlockPos> relativePositions
    ) {
        Set<ChunkPos> result = new HashSet<>();
        for (BlockPos relative : relativePositions) {
            BlockPos absolute = anchor.offset(relative);
            result.add(new ChunkPos(absolute.getX() >> 4, absolute.getZ() >> 4));
        }
        return Set.copyOf(result);
    }

    private static Set<ChunkPos> journalBlockChunkPositions(
            BlockPos anchor,
            ShipMaterializationSavedData journal
    ) {
        return collectBlockChunkPositions(anchor, journal.relativePositions());
    }

    private static CompletableFuture<CopyResult> rollbackAndPersistAsync(
            MinecraftServer server,
            ServerLevel destinationLevel,
            ShipMaterializationSavedData journal,
            Set<ChunkPos> destinationChunkPositions,
            CopyResult originalResult
    ) {
        if (!rollbackMaterialization(destinationLevel, journal)) {
            ASYNC_TRANSFER_PENDING.remove(server);
            return CompletableFuture.completedFuture(CopyResult.failure(Failure.PLACEMENT_FAILED));
        }

        ASYNC_TRANSFER_PENDING.put(server, true);
        CompletableFuture<CopyResult> rollback = new CompletableFuture<>();
        flushLevelAsync(destinationLevel, destinationChunkPositions).whenComplete((ignored, error) ->
                server.execute(() -> {
                    if (error != null) {
                        OrbisCraft.LOGGER.error(
                                "Ship transfer rollback could not be persisted; recovery journal retained.",
                                error
                        );
                        ASYNC_TRANSFER_PENDING.remove(server);
                        rollback.complete(CopyResult.failure(Failure.PLACEMENT_FAILED));
                        return;
                    }
                    journal.clear();
                    server.getDataStorage().saveAndJoin();
                    ASYNC_TRANSFER_PENDING.remove(server);
                    rollback.complete(originalResult);
                }));
        return rollback;
    }

    /**
     * Resolves a persisted materialization journal after a server restart.
     * Pre-commit phases are rolled back because the source has not been touched.
     * The commit phase is completed idempotently only after the destination is verified.
     */
    public static MaterializationRecovery recoverMaterialization(MinecraftServer server) {
        MaterializationRecovery completed = COMPLETED_RECOVERIES.remove(server);
        if (completed != null) {
            return completed;
        }

        ShipMaterializationSavedData journal = ShipMaterializationSavedData.get(server);
        if (!journal.isActive()) {
            return MaterializationRecovery.NONE;
        }
        if (ASYNC_RECOVERY_PENDING.containsKey(server)) {
            return MaterializationRecovery.WAITING;
        }
        if (ASYNC_TRANSFER_PENDING.containsKey(server)) {
            return MaterializationRecovery.WAITING;
        }
        Long retryAt = RECOVERY_RETRY_AT.get(server);
        if (retryAt != null && server.overworld().getGameTime() < retryAt) {
            return MaterializationRecovery.WAITING;
        }

        ServerLevel sourceLevel = findLevel(server, journal.sourceDimension());
        String destinationDimension = journal.destinationDimension().isBlank()
                ? journal.sourceDimension()
                : journal.destinationDimension();
        ServerLevel destinationLevel = findLevel(server, destinationDimension);
        if (sourceLevel == null || destinationLevel == null) {
            return MaterializationRecovery.WAITING;
        }

        RecoveryTicketState tickets = ensureRecoveryTickets(
                server,
                sourceLevel,
                destinationLevel,
                journal
        );
        if (!allJournalChunksLoaded(sourceLevel, destinationLevel, journal)) {
            return MaterializationRecovery.WAITING;
        }

        if (sourceLevel != destinationLevel) {
            boolean committing = "COMMITTING_SOURCE_REMOVAL".equals(journal.phase());
            if (committing) {
                if (!verifyAndRemoveSource(sourceLevel, destinationLevel, journal)) {
                    releaseRecoveryTickets(server, tickets);
                    return MaterializationRecovery.WAITING;
                }
                OrbisCraft.LOGGER.info(
                        "Ship transfer recovery: source removal is verified; scheduling asynchronous source persistence."
                );
                ASYNC_RECOVERY_PENDING.put(server, true);
                flushLevelAsync(sourceLevel, journalBlockChunkPositions(journal.sourceAnchor(), journal)).whenComplete((ignored, error) ->
                        server.execute(() -> {
                            try {
                                if (error != null) {
                                    OrbisCraft.LOGGER.error(
                                            "Ship transfer recovery: source persistence failed; commit journal retained.",
                                            error
                                    );
                                    RECOVERY_RETRY_AT.put(server, server.overworld().getGameTime() + 20L);
                                    return;
                                }
                                ShipTravelSavedData travelData = ShipTravelSavedData.get(server);
                                travelData.markCrossDimensionTransferCommitted(
                                        server,
                                        sourceLevel,
                                        destinationLevel,
                                        journal.sourceDimension(),
                                        journal.sourceAnchor(),
                                        journal.destinationDimension(),
                                        journal.destinationAnchor(),
                                        journal.blockCount(),
                                        journal.blockEntityCount(),
                                        journal.entityCount(),
                                        travelData.playerSnapshots(),
                                        journal.sourceEntityIds(),
                                        journal.destinationEntityIds()
                                );
                                journal.clear();
                                server.getDataStorage().saveAndJoin();
                                COMPLETED_RECOVERIES.put(
                                        server,
                                        MaterializationRecovery.CROSS_DIMENSION_COMMITTED
                                );
                                RECOVERY_RETRY_AT.remove(server);
                                OrbisCraft.LOGGER.info(
                                        "Ship transfer recovery: cross-dimension commit persisted successfully."
                                );
                            } catch (RuntimeException exception) {
                                OrbisCraft.LOGGER.error(
                                        "Ship transfer recovery: could not finalize the committed transfer.",
                                        exception
                                );
                                RECOVERY_RETRY_AT.put(server, server.overworld().getGameTime() + 20L);
                            } finally {
                                ASYNC_RECOVERY_PENDING.remove(server);
                                releaseRecoveryTickets(server, tickets);
                            }
                        }));
            } else {
                // COPY/CLONING are safe to undo because the original ship still exists.
                if (!rollbackMaterialization(destinationLevel, journal)) {
                    releaseRecoveryTickets(server, tickets);
                    return MaterializationRecovery.WAITING;
                }
                OrbisCraft.LOGGER.info(
                        "Ship transfer recovery: rolled back the incomplete destination copy; scheduling asynchronous persistence."
                );
                ASYNC_RECOVERY_PENDING.put(server, true);
                flushLevelAsync(destinationLevel, journalBlockChunkPositions(journal.destinationAnchor(), journal)).whenComplete((ignored, error) ->
                        server.execute(() -> {
                            try {
                                if (error != null) {
                                    OrbisCraft.LOGGER.error(
                                            "Ship transfer recovery: rollback persistence failed; recovery journal retained.",
                                            error
                                    );
                                    RECOVERY_RETRY_AT.put(server, server.overworld().getGameTime() + 20L);
                                    return;
                                }
                                journal.clear();
                                server.getDataStorage().saveAndJoin();
                                COMPLETED_RECOVERIES.put(server, MaterializationRecovery.ROLLED_BACK);
                                RECOVERY_RETRY_AT.remove(server);
                                OrbisCraft.LOGGER.info(
                                        "Ship transfer recovery: incomplete copy safely rolled back and persisted."
                                );
                            } catch (RuntimeException exception) {
                                OrbisCraft.LOGGER.error(
                                        "Ship transfer recovery: could not clear the rolled-back journal.",
                                        exception
                                );
                                RECOVERY_RETRY_AT.put(server, server.overworld().getGameTime() + 20L);
                            } finally {
                                ASYNC_RECOVERY_PENDING.remove(server);
                                releaseRecoveryTickets(server, tickets);
                            }
                        }));
            }
            return MaterializationRecovery.WAITING;
        }

        try {
            if ("COMMITTING_SOURCE_REMOVAL".equals(journal.phase())) {
                if (!completeMaterialization(sourceLevel, destinationLevel, journal)) {
                    return MaterializationRecovery.WAITING;
                }
                return MaterializationRecovery.COMMITTED;
            }

            // COPY and CLONING are safe to undo: source blocks and source entities remain intact.
            if (!rollbackMaterialization(destinationLevel, journal)) {
                return MaterializationRecovery.WAITING;
            }
            destinationLevel.getChunkSource().save(true);
            journal.clear();
            server.getDataStorage().saveAndJoin();
            return MaterializationRecovery.ROLLED_BACK;
        } finally {
            releaseRecoveryTickets(server, tickets);
        }
    }

    private static BlockCopyExecution copyBlocksCaptured(
            ServerLevel level,
            ShipBlueprintData blueprint,
            BlockPos targetAnchorPos
    ) {
        Failure preflight = validatePlacementArea(level, blueprint, targetAnchorPos);
        if (preflight != Failure.NONE) {
            return BlockCopyExecution.failure(preflight);
        }

        List<Placement> placements = new ArrayList<>(blueprint.blocks().size());
        for (BlueprintBlock block : blueprint.blocks()) {
            placements.add(new Placement(
                    targetAnchorPos.offset(block.relativePos()),
                    block.state(),
                    block.blockEntityData()
            ));
        }
        placements.sort(Comparator
                .comparingInt((Placement placement) -> placement.pos().getY())
                .thenComparingInt(placement -> placement.pos().getZ())
                .thenComparingInt(placement -> placement.pos().getX()));

        List<BlockPos> placedBlocks = new ArrayList<>(placements.size());
        for (Placement placement : placements) {
            if (!level.setBlock(placement.pos(), placement.state(), SHIP_TRANSFER_BLOCK_UPDATE_FLAGS)) {
                rollbackBlocks(level, placedBlocks);
                return BlockCopyExecution.failure(Failure.PLACEMENT_FAILED);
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
                    return BlockCopyExecution.failure(Failure.BLOCK_ENTITY_RESTORE_FAILED);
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
            return BlockCopyExecution.failure(Failure.BLOCK_ENTITY_RESTORE_FAILED);
        }

        return BlockCopyExecution.success(
                CopyResult.success(placements.size(), copiedBlockEntities, 0),
                placedBlocks
        );
    }

    private static EntityCopyExecution copyEntitiesCaptured(
            ServerLevel level,
            ShipBlueprintData blueprint,
            BlockPos targetAnchorPos,
            List<UUID> destinationEntityIds
    ) {
        Map<UUID, UUID> replacementIds = new HashMap<>();
        int idIndex = 0;
        for (BlueprintEntity snapshot : blueprint.entities()) {
            for (UUID sourceId : snapshot.entityIds()) {
                if (idIndex >= destinationEntityIds.size()) {
                    return EntityCopyExecution.failure(Failure.ENTITY_LOAD_FAILED);
                }
                replacementIds.put(sourceId, destinationEntityIds.get(idIndex++));
            }
        }
        if (idIndex != destinationEntityIds.size()) {
            return EntityCopyExecution.failure(Failure.ENTITY_LOAD_FAILED);
        }

        BlockPos offset = targetAnchorPos.subtract(blueprint.sourceAnchor());
        List<Entity> spawnedRoots = new ArrayList<>(blueprint.entities().size());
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
                            UUID replacement = replacementIds.get(entity.getUUID());
                            if (replacement == null) {
                                throw new IllegalStateException("A ship entity UUID is missing from the materialization journal");
                            }
                            entity.setUUID(replacement);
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
                return EntityCopyExecution.failure(Failure.ENTITY_LOAD_FAILED);
            }

            if (clone == null || !level.tryAddFreshEntityWithPassengers(clone)) {
                if (clone != null) {
                    discardEntityTree(clone);
                }
                rollbackEntities(spawnedRoots);
                return EntityCopyExecution.failure(Failure.ENTITY_LOAD_FAILED);
            }

            spawnedRoots.add(clone);
            copiedEntities += snapshot.entityCount();
        }

        return EntityCopyExecution.success(
                CopyResult.success(0, 0, copiedEntities),
                spawnedRoots
        );
    }

    private static boolean rollbackMaterialization(
            ServerLevel level,
            ShipMaterializationSavedData journal
    ) {
        List<BlockPos> positions = journal.relativePositions();
        List<String> stateKeys = journal.stateKeys();
        // Validate the whole rollback footprint first. Never delete a block
        // that is not part of the interrupted copy.
        for (int i = 0; i < positions.size(); i++) {
            BlockPos target = journal.destinationAnchor().offset(positions.get(i));
            if (!level.hasChunkAt(target)) {
                return false;
            }
            var state = level.getBlockState(target);
            if (!state.isAir() && !state.toString().equals(stateKeys.get(i))) {
                return false;
            }
        }

        for (int i = positions.size() - 1; i >= 0; i--) {
            BlockPos target = journal.destinationAnchor().offset(positions.get(i));
            if (!level.getBlockState(target).isAir()) {
                level.setBlock(target, Blocks.AIR.defaultBlockState(), SHIP_TRANSFER_BLOCK_UPDATE_FLAGS);
                if (!level.getBlockState(target).isAir()) {
                    return false;
                }
            }
        }
        for (UUID cloneId : journal.destinationEntityIds()) {
            Entity clone = level.getEntity(cloneId);
            if (clone != null) {
                clone.discard();
            }
        }
        return true;
    }

    private static List<BlockPos> collectRelativeEntityPositions(ShipBlueprintData blueprint) {
        return blueprint.entities().stream()
                .flatMap(entity -> entity.relativePositions().stream())
                .map(BlockPos::immutable)
                .toList();
    }

    private static RecoveryTicketState ensureRecoveryTickets(
            MinecraftServer server,
            ServerLevel sourceLevel,
            ServerLevel destinationLevel,
            ShipMaterializationSavedData journal
    ) {
        RecoveryTicketState current = RECOVERY_TICKETS.get(server);
        if (current != null && current.matches(sourceLevel, destinationLevel, journal)) {
            return current;
        }
        if (current != null) {
            current.release();
            RECOVERY_TICKETS.remove(server);
        }

        Set<ChunkPos> sourceChunks = new HashSet<>();
        Set<ChunkPos> destinationChunks = new HashSet<>();
        for (BlockPos relative : journal.relativePositions()) {
            addChunk(sourceChunks, journal.sourceAnchor().offset(relative));
            addChunk(destinationChunks, journal.destinationAnchor().offset(relative));
        }
        for (BlockPos relative : journal.relativeEntityPositions()) {
            addChunk(sourceChunks, journal.sourceAnchor().offset(relative));
            addChunk(destinationChunks, journal.destinationAnchor().offset(relative));
        }

        if (sourceLevel == destinationLevel) {
            sourceChunks.addAll(destinationChunks);
            destinationChunks = Set.of();
        }

        RecoveryTicketState created = new RecoveryTicketState(
                sourceLevel,
                destinationLevel,
                sourceChunks,
                destinationChunks,
                journal.sourceAnchor(),
                journal.destinationAnchor(),
                journal.relativePositions(),
                journal.relativeEntityPositions()
        );
        created.acquire();
        RECOVERY_TICKETS.put(server, created);
        return created;
    }

    private static void addChunk(Set<ChunkPos> chunks, BlockPos pos) {
        chunks.add(new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4));
    }

    private static boolean allJournalChunksLoaded(
            ServerLevel sourceLevel,
            ServerLevel destinationLevel,
            ShipMaterializationSavedData journal
    ) {
        for (BlockPos relative : journal.relativePositions()) {
            if (!sourceLevel.hasChunkAt(journal.sourceAnchor().offset(relative))
                    || !destinationLevel.hasChunkAt(journal.destinationAnchor().offset(relative))) {
                return false;
            }
        }
        for (BlockPos relative : journal.relativeEntityPositions()) {
            if (!sourceLevel.hasChunkAt(journal.sourceAnchor().offset(relative))
                    || !destinationLevel.hasChunkAt(journal.destinationAnchor().offset(relative))) {
                return false;
            }
        }
        return true;
    }

    private static void releaseRecoveryTickets(
            MinecraftServer server,
            RecoveryTicketState tickets
    ) {
        if (tickets != null) {
            tickets.release();
        }
        RECOVERY_TICKETS.remove(server);
    }

    private static final class RecoveryTicketState {
        private final ServerLevel sourceLevel;
        private final ServerLevel destinationLevel;
        private final Set<ChunkPos> sourceChunks;
        private final Set<ChunkPos> destinationChunks;
        private final BlockPos sourceAnchor;
        private final BlockPos destinationAnchor;
        private final List<BlockPos> relativePositions;
        private final List<BlockPos> relativeEntityPositions;

        private RecoveryTicketState(
                ServerLevel sourceLevel,
                ServerLevel destinationLevel,
                Set<ChunkPos> sourceChunks,
                Set<ChunkPos> destinationChunks,
                BlockPos sourceAnchor,
                BlockPos destinationAnchor,
                List<BlockPos> relativePositions,
                List<BlockPos> relativeEntityPositions
        ) {
            this.sourceLevel = sourceLevel;
            this.destinationLevel = destinationLevel;
            this.sourceChunks = Set.copyOf(sourceChunks);
            this.destinationChunks = Set.copyOf(destinationChunks);
            this.sourceAnchor = sourceAnchor.immutable();
            this.destinationAnchor = destinationAnchor.immutable();
            this.relativePositions = List.copyOf(relativePositions);
            this.relativeEntityPositions = List.copyOf(relativeEntityPositions);
        }

        private boolean matches(
                ServerLevel source,
                ServerLevel destination,
                ShipMaterializationSavedData journal
        ) {
            return sourceLevel == source
                    && destinationLevel == destination
                    && sourceAnchor.equals(journal.sourceAnchor())
                    && destinationAnchor.equals(journal.destinationAnchor())
                    && relativePositions.equals(journal.relativePositions())
                    && relativeEntityPositions.equals(journal.relativeEntityPositions());
        }

        private void acquire() {
            for (ChunkPos chunk : sourceChunks) {
                sourceLevel.getChunkSource().addTicketAndLoadWithRadius(
                        MATERIALIZATION_RECOVERY_TICKET,
                        chunk,
                        0
                );
            }
            for (ChunkPos chunk : destinationChunks) {
                destinationLevel.getChunkSource().addTicketAndLoadWithRadius(
                        MATERIALIZATION_RECOVERY_TICKET,
                        chunk,
                        0
                );
            }
        }

        private void release() {
            for (ChunkPos chunk : sourceChunks) {
                sourceLevel.getChunkSource().removeTicketWithRadius(
                        MATERIALIZATION_RECOVERY_TICKET,
                        chunk,
                        0
                );
            }
            for (ChunkPos chunk : destinationChunks) {
                destinationLevel.getChunkSource().removeTicketWithRadius(
                        MATERIALIZATION_RECOVERY_TICKET,
                        chunk,
                        0
                );
            }
        }
    }

    /**
     * Verifies the fully persisted destination and removes only the matching
     * original ship. Persistence of the source is deliberately handled by the
     * caller so cross-dimension transfers can wait asynchronously.
     */
    private static boolean verifyAndRemoveSource(
            ServerLevel sourceLevel,
            ServerLevel destinationLevel,
            ShipMaterializationSavedData journal
    ) {
        long verificationStartedAt = System.nanoTime();
        OrbisCraft.LOGGER.info(
                "Ship transfer commit: verifying destination {} at {} using the persisted ship footprint.",
                destinationLevel.dimension().identifier(),
                journal.destinationAnchor()
        );
        String verificationFailure = verifyDestinationFootprint(destinationLevel, journal);
        if (verificationFailure != null) {
            OrbisCraft.LOGGER.error(
                    "Ship transfer commit: destination verification failed after {} ms (reason={}, blocks={}, blockEntities={}/{}).",
                    (System.nanoTime() - verificationStartedAt) / 1_000_000L,
                    verificationFailure,
                    journal.relativePositions().size(),
                    countDestinationBlockEntities(destinationLevel, journal),
                    journal.blockEntityCount()
            );
            return false;
        }
        OrbisCraft.LOGGER.info(
                "Ship transfer commit: destination footprint verified in {} ms.",
                (System.nanoTime() - verificationStartedAt) / 1_000_000L
        );

        // A missing cloned entity must never cause deletion of the only remaining original.
        for (UUID cloneId : journal.destinationEntityIds()) {
            if (destinationLevel.getEntity(cloneId) == null) {
                OrbisCraft.LOGGER.error(
                        "Ship transfer commit: destination entity {} is missing; original ship retained.",
                        cloneId
                );
                return false;
            }
        }

        List<BlockPos> positions = journal.relativePositions();
        List<String> stateKeys = journal.stateKeys();
        for (int i = 0; i < positions.size(); i++) {
            BlockPos source = journal.sourceAnchor().offset(positions.get(i));
            if (!sourceLevel.hasChunkAt(source)) {
                return false;
            }
            String state = sourceLevel.getBlockState(source).toString();
            if (!sourceLevel.getBlockState(source).isAir() && !state.equals(stateKeys.get(i))) {
                // Never erase an unrelated block that appeared at the old location.
                return false;
            }
        }

        for (int i = positions.size() - 1; i >= 0; i--) {
            BlockPos source = journal.sourceAnchor().offset(positions.get(i));
            if (!sourceLevel.getBlockState(source).isAir()) {
                sourceLevel.setBlock(source, Blocks.AIR.defaultBlockState(), SHIP_TRANSFER_BLOCK_UPDATE_FLAGS);
                if (!sourceLevel.getBlockState(source).isAir()) {
                    return false;
                }
            }
        }

        for (UUID sourceId : journal.sourceEntityIds()) {
            Entity original = sourceLevel.getEntity(sourceId);
            if (original != null) {
                original.discard();
            }
        }
        OrbisCraft.LOGGER.info(
                "Ship transfer commit: removed the original ship from {} at {}.",
                sourceLevel.dimension().identifier(),
                journal.sourceAnchor()
        );
        return true;
    }

    /**
     * Verifies only positions recorded by the transaction journal.
     *
     * A connected-block flood fill is not suitable here: it also probes empty
     * neighboring chunks around the hull and can report UNLOADED_CHUNK even
     * though every ship block was copied and persisted successfully.
     */
    private static String verifyDestinationFootprint(
            ServerLevel destinationLevel,
            ShipMaterializationSavedData journal
    ) {
        List<BlockPos> positions = journal.relativePositions();
        List<String> expectedStates = journal.stateKeys();
        if (positions.size() != expectedStates.size()) {
            return "JOURNAL_INCOMPLETE";
        }

        for (int index = 0; index < positions.size(); index++) {
            BlockPos destination = journal.destinationAnchor().offset(positions.get(index));
            if (!destinationLevel.hasChunkAt(destination)) {
                return "UNLOADED_CHUNK";
            }
            if (!destinationLevel.getBlockState(destination).toString().equals(expectedStates.get(index))) {
                return "BLOCK_STATE_MISMATCH";
            }
        }

        int actualBlockEntities = countDestinationBlockEntities(destinationLevel, journal);
        if (actualBlockEntities != journal.blockEntityCount()) {
            return "BLOCK_ENTITY_COUNT_MISMATCH";
        }
        return null;
    }

    private static int countDestinationBlockEntities(
            ServerLevel destinationLevel,
            ShipMaterializationSavedData journal
    ) {
        int count = 0;
        for (BlockPos relative : journal.relativePositions()) {
            BlockPos destination = journal.destinationAnchor().offset(relative);
            if (destinationLevel.hasChunkAt(destination)
                    && destinationLevel.getBlockEntity(destination) != null) {
                count++;
            }
        }
        return count;
    }

    private static boolean completeMaterialization(
            ServerLevel sourceLevel,
            ServerLevel destinationLevel,
            ShipMaterializationSavedData journal
    ) {
        if (!verifyAndRemoveSource(sourceLevel, destinationLevel, journal)) {
            return false;
        }

        long sourceSaveStartedAt = System.nanoTime();
        OrbisCraft.LOGGER.info("Ship transfer commit: source removed; flushing source chunks.");
        sourceLevel.getChunkSource().save(true);
        OrbisCraft.LOGGER.info(
                "Ship transfer commit: source chunks flushed in {} ms.",
                (System.nanoTime() - sourceSaveStartedAt) / 1_000_000L
        );
        if (sourceLevel != destinationLevel) {
            ShipTravelSavedData.get(sourceLevel.getServer()).markTransferCommitted(
                    sourceLevel.getServer(),
                    journal.sourceDimension(),
                    journal.sourceAnchor(),
                    journal.destinationDimension(),
                    journal.destinationAnchor(),
                    journal.blockCount(),
                    journal.blockEntityCount(),
                    journal.entityCount(),
                    List.of()
            );
        }
        ShipMaterializationSavedData.get(sourceLevel.getServer()).clear();
        long finalSaveStartedAt = System.nanoTime();
        OrbisCraft.LOGGER.info("Ship transfer commit: persisting completed travel state and clearing journal.");
        sourceLevel.getServer().getDataStorage().saveAndJoin();
        OrbisCraft.LOGGER.info(
                "Ship transfer commit: final saved-data flush completed in {} ms.",
                (System.nanoTime() - finalSaveStartedAt) / 1_000_000L
        );
        return true;
    }

    private static ServerLevel findLevel(MinecraftServer server, String dimension) {
        for (ServerLevel candidate : server.getAllLevels()) {
            if (candidate.dimension().identifier().toString().equals(dimension)) {
                return candidate;
            }
        }
        return null;
    }

    private static String blockFingerprint(ShipBlueprintData blueprint) {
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
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public enum MaterializationRecovery {
        NONE,
        WAITING,
        ROLLED_BACK,
        COMMITTED,
        CROSS_DIMENSION_COMMITTED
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
     * Captures online players physically aboard the connected ship. The
     * snapshot is taken immediately before materialization, not when the
     * travel timer starts, so movement during the flight is preserved.
     */
    public static List<ShipPlayerTransfer.Snapshot> captureAboardPlayers(
            ServerLevel level,
            BlockPos anchorPos
    ) {
        CaptureResult capture = captureFromAnchor(level, anchorPos);
        if (!capture.success()) {
            return List.of();
        }
        List<BlockPos> relativeBlocks = capture.blueprint().blocks().stream()
                .map(BlueprintBlock::relativePos)
                .toList();
        return ShipPlayerTransfer.capture(level, anchorPos, relativeBlocks);
    }

    /**
     * Captures occupants from the translated ship deck without querying block
     * positions above the source world's build range. Collision shapes are
     * read at sourceAnchor and projected to virtualAnchor for support checks.
     */
    public static List<ShipPlayerTransfer.Snapshot> captureAboardPlayersAtVirtualAnchor(
            ServerLevel level,
            BlockPos sourceAnchor,
            BlockPos virtualAnchor
    ) {
        CaptureResult capture = captureFromAnchor(level, sourceAnchor);
        if (!capture.success()) {
            return List.of();
        }
        List<BlockPos> relativeBlocks = capture.blueprint().blocks().stream()
                .map(BlueprintBlock::relativePos)
                .toList();
        return ShipPlayerTransfer.captureAtVirtualAnchor(
                level,
                sourceAnchor,
                virtualAnchor,
                relativeBlocks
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

    /** Resolves the connected launch anchor for a validated pilot seat. */
    public static BlockPos resolvePilotSeatAnchor(ServerLevel level, BlockPos pilotSeatPos) {
        if (level == null || pilotSeatPos == null) {
            return null;
        }
        CaptureResult capture = capture(level, pilotSeatPos);
        return capture.success() ? capture.blueprint().sourceAnchor() : null;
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
                shipBounds.inflate(0.0, 0.25, 0.0),
                entity -> !(entity instanceof Player)
                        && entity.getVehicle() == null
                        && !entity.entityTags().contains(PilotSeatController.PILOT_SEAT_HANDLE_TAG)
                        && entity.shouldBeSaved()
        );

        List<BlueprintEntity> result = new ArrayList<>();
        int totalEntityCount = 0;

        for (Entity root : roots) {
            // Serialize the vehicle and its non-player passengers only.
            // Player passengers are detached briefly and restored immediately.
            List<PlayerMount> detachedPlayers = root.getSelfAndPassengers()
                    .filter(Player.class::isInstance)
                    .map(passenger -> new PlayerMount((Player) passenger, passenger.getVehicle()))
                    .filter(mount -> mount.vehicle() != null)
                    .toList();
            for (PlayerMount mount : detachedPlayers) {
                mount.player().stopRiding();
            }

            try {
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
            } finally {
                for (PlayerMount mount : detachedPlayers) {
                    Player passenger = mount.player();
                    Entity vehicle = mount.vehicle();
                    if (passenger.isAlive() && passenger.getVehicle() == null && vehicle.isAlive()) {
                        passenger.startRiding(vehicle, true, true);
                    }
                }
            }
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

    private record BlockCopyExecution(CopyResult result, List<BlockPos> placedBlocks) {
        private static BlockCopyExecution success(CopyResult result, List<BlockPos> placedBlocks) {
            return new BlockCopyExecution(result, List.copyOf(placedBlocks));
        }

        private static BlockCopyExecution failure(Failure failure) {
            return new BlockCopyExecution(CopyResult.failure(failure), List.of());
        }
    }

    private record EntityCopyExecution(CopyResult result, List<Entity> spawnedRoots) {
        private static EntityCopyExecution success(CopyResult result, List<Entity> spawnedRoots) {
            return new EntityCopyExecution(result, List.copyOf(spawnedRoots));
        }

        private static EntityCopyExecution failure(Failure failure) {
            return new EntityCopyExecution(CopyResult.failure(failure), List.of());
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

    private record PlayerMount(Player player, Entity vehicle) {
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
