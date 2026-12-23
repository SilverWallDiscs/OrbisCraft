package dev.silverwall.orbiscraft.block;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.network.ShipTravelPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;

/**
 * World-persistent travel journal shared by every dimension.
 *
 * The active timer is based on overworld game time, so it pauses while the
 * server is stopped and resumes from the same elapsed tick after the next load.
 * Once the timer ends, the ship is materialized in the destination dimension
 * through ShipBlueprint's durable cross-dimension transaction.
 */
public final class ShipTravelSavedData extends SavedData {
    private static final TicketType LANDING_TRANSFER_TICKET =
            new TicketType(12000L, TicketType.FLAG_LOADING);

    private static final Codec<UUID> UUID_CODEC = Codec.STRING.xmap(
            UUID::fromString,
            UUID::toString
    );

    private static final Codec<ShipPlayerTransfer.Snapshot> PLAYER_SNAPSHOT_CODEC =
            RecordCodecBuilder.create(instance -> instance.group(
                    UUID_CODEC.fieldOf("player_id").forGetter(ShipPlayerTransfer.Snapshot::playerId),
                    Codec.DOUBLE.fieldOf("relative_x").forGetter(snapshot -> snapshot.relativePosition().x),
                    Codec.DOUBLE.fieldOf("relative_y").forGetter(snapshot -> snapshot.relativePosition().y),
                    Codec.DOUBLE.fieldOf("relative_z").forGetter(snapshot -> snapshot.relativePosition().z),
                    Codec.DOUBLE.fieldOf("velocity_x").forGetter(snapshot -> snapshot.velocity().x),
                    Codec.DOUBLE.fieldOf("velocity_y").forGetter(snapshot -> snapshot.velocity().y),
                    Codec.DOUBLE.fieldOf("velocity_z").forGetter(snapshot -> snapshot.velocity().z),
                    Codec.FLOAT.fieldOf("yaw").forGetter(ShipPlayerTransfer.Snapshot::yaw),
                    Codec.FLOAT.fieldOf("pitch").forGetter(ShipPlayerTransfer.Snapshot::pitch),
                    Codec.BOOL.fieldOf("on_ground").forGetter(ShipPlayerTransfer.Snapshot::onGround),
                    Codec.DOUBLE.fieldOf("fall_distance").forGetter(ShipPlayerTransfer.Snapshot::fallDistance),
                    Codec.STRING.optionalFieldOf("vehicle_id", "")
                            .forGetter(snapshot -> snapshot.vehicleId() == null ? "" : snapshot.vehicleId().toString())
            ).apply(instance, (playerId, rx, ry, rz, vx, vy, vz, yaw, pitch, onGround, fallDistance, vehicleId) ->
                    new ShipPlayerTransfer.Snapshot(
                            playerId,
                            new Vec3(rx, ry, rz),
                            new Vec3(vx, vy, vz),
                            yaw,
                            pitch,
                            onGround,
                            fallDistance,
                            vehicleId.isBlank() ? null : UUID.fromString(vehicleId)
                    )
            ));

    private static final Codec<ShipTravelSavedData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("active", false).forGetter(data -> data.active),
            Codec.STRING.optionalFieldOf("phase", "IDLE").forGetter(data -> data.phase),
            Codec.STRING.optionalFieldOf("source_dimension", "").forGetter(data -> data.sourceDimension),
            BlockPos.CODEC.optionalFieldOf("source_anchor", BlockPos.ZERO).forGetter(data -> data.sourceAnchor),
            Codec.STRING.optionalFieldOf("destination_dimension", "").forGetter(data -> data.destinationDimension),
            BlockPos.CODEC.optionalFieldOf("destination_anchor", BlockPos.ZERO).forGetter(data -> data.destinationAnchor),
            Codec.LONG.optionalFieldOf("start_game_time", 0L).forGetter(data -> data.startGameTime),
            Codec.LONG.optionalFieldOf("elapsed_ticks", 0L).forGetter(data -> data.elapsedTicks),
            Codec.LONG.optionalFieldOf("duration_ticks", 0L).forGetter(data -> data.durationTicks),
            PLAYER_SNAPSHOT_CODEC.listOf().optionalFieldOf("player_snapshots", List.of())
                    .forGetter(data -> data.playerSnapshots),
            PLAYER_SNAPSHOT_CODEC.listOf().optionalFieldOf("pending_player_snapshots", List.of())
                    .forGetter(data -> data.pendingPlayerSnapshots),
            Codec.BOOL.optionalFieldOf("player_snapshots_captured", false)
                    .forGetter(data -> data.playerSnapshotsCaptured),
            UUID_CODEC.listOf().optionalFieldOf("source_entity_ids", List.of())
                    .forGetter(data -> data.sourceEntityIds),
            UUID_CODEC.listOf().optionalFieldOf("destination_entity_ids", List.of())
                    .forGetter(data -> data.destinationEntityIds),
            Codec.LONG.optionalFieldOf("completed_trips", 0L).forGetter(data -> data.completedTrips),
            Codec.LONG.optionalFieldOf("consecutive_trips", 0L).forGetter(data -> data.consecutiveTrips)
    ).apply(instance, ShipTravelSavedData::new));

    private static final SavedDataType<ShipTravelSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_travel"),
            ShipTravelSavedData::new,
            CODEC,
            null
    );

    private boolean hasRecord;
    private boolean active;
    private String phase;
    private String sourceDimension;
    private BlockPos sourceAnchor;
    private String destinationDimension;
    private BlockPos destinationAnchor;
    private long startGameTime;
    private long elapsedTicks;
    private long durationTicks;
    private List<ShipPlayerTransfer.Snapshot> playerSnapshots = List.of();
    private List<ShipPlayerTransfer.Snapshot> pendingPlayerSnapshots = List.of();
    private boolean playerSnapshotsCaptured;
    private List<UUID> sourceEntityIds = List.of();
    private List<UUID> destinationEntityIds = List.of();
    private long completedTrips;
    private long consecutiveTrips;
    private final Set<UUID> pendingTransfersInFlight = new HashSet<>();
    private long lastPendingRetryTick = Long.MIN_VALUE;
    private long lastCheckpointSecond;
    private long lastBroadcastSecond = Long.MIN_VALUE;
    private boolean transferPending;
    private long transferStartedNanos;
    private ServerLevel pendingDestinationLevel;
    private List<ChunkPos> pendingTicketedChunks = List.of();

    public ShipTravelSavedData() {
        this(false, "IDLE", "", BlockPos.ZERO, "", BlockPos.ZERO,
                0L, 0L, 0L, List.of(), List.of(), false, List.of(), List.of(), 0L, 0L);
    }

    private ShipTravelSavedData(
            boolean active,
            String phase,
            String sourceDimension,
            BlockPos sourceAnchor,
            String destinationDimension,
            BlockPos destinationAnchor,
            long startGameTime,
            long elapsedTicks,
            long durationTicks,
            List<ShipPlayerTransfer.Snapshot> playerSnapshots,
            List<ShipPlayerTransfer.Snapshot> pendingPlayerSnapshots,
            boolean playerSnapshotsCaptured,
            List<UUID> sourceEntityIds,
            List<UUID> destinationEntityIds,
            long completedTrips,
            long consecutiveTrips
    ) {
        this.hasRecord = active || !"IDLE".equals(phase);
        this.active = active;
        this.phase = phase;
        this.sourceDimension = sourceDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.destinationDimension = destinationDimension;
        this.destinationAnchor = destinationAnchor.immutable();
        this.startGameTime = startGameTime;
        this.elapsedTicks = Math.max(0L, elapsedTicks);
        this.durationTicks = Math.max(0L, durationTicks);
        this.playerSnapshots = List.copyOf(playerSnapshots);
        this.pendingPlayerSnapshots = List.copyOf(pendingPlayerSnapshots);
        // Existing saves may contain a passenger manifest but predate the explicit marker.
        this.playerSnapshotsCaptured = playerSnapshotsCaptured || !this.playerSnapshots.isEmpty();
        this.sourceEntityIds = List.copyOf(sourceEntityIds);
        this.destinationEntityIds = List.copyOf(destinationEntityIds);
        this.completedTrips = Math.max(0L, completedTrips);
        this.consecutiveTrips = Math.max(0L, consecutiveTrips);
        this.lastCheckpointSecond = this.elapsedTicks / 20L;
    }

    public static ShipTravelSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    /** Persists the aboard manifest before the first destination write can begin. */
    private void setPlayerSnapshots(MinecraftServer server, List<ShipPlayerTransfer.Snapshot> snapshots) {
        this.playerSnapshots = snapshots == null ? List.of() : List.copyOf(snapshots);
        this.playerSnapshotsCaptured = true;
        this.sourceEntityIds = List.of();
        this.destinationEntityIds = List.of();
        setDirty();
        server.getDataStorage().saveAndJoin();
    }

    /**
     * Starts a destination-preflighted trip. The durable timer drives the
     * travel HUD and then triggers the actual cross-dimension ship transfer.
     */
    public boolean beginSimulation(
            String sourceDimension,
            BlockPos sourceAnchor,
            String destinationDimension,
            BlockPos destinationAnchor,
            long durationTicks,
            long currentGameTime
    ) {
        if (active || !pendingPlayerSnapshots.isEmpty() || durationTicks < 20L) {
            return false;
        }

        this.hasRecord = true;
        this.active = true;
        this.phase = "CINEMATIC";
        this.sourceDimension = sourceDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.destinationDimension = destinationDimension;
        this.destinationAnchor = destinationAnchor.immutable();
        this.startGameTime = currentGameTime;
        this.elapsedTicks = 0L;
        this.durationTicks = durationTicks;
        this.playerSnapshots = List.of();
        this.playerSnapshotsCaptured = false;
        this.sourceEntityIds = List.of();
        this.destinationEntityIds = List.of();
        this.lastCheckpointSecond = -1L;
        this.lastBroadcastSecond = Long.MIN_VALUE;
        this.transferPending = false;
        this.transferStartedNanos = 0L;
        this.pendingDestinationLevel = null;
        this.pendingTicketedChunks = List.of();
        setDirty();
        return true;
    }

    /**
     * Starts the existing five-stage travel cinematic with an explicit
     * passenger manifest. An empty manifest remains authoritative and must
     * not trigger a fallback capture from the old source deck.
     */
    public boolean beginOrbitalSimulation(
            String sourceDimension,
            BlockPos sourceAnchor,
            String destinationDimension,
            BlockPos destinationAnchor,
            long durationTicks,
            long currentGameTime,
            List<ShipPlayerTransfer.Snapshot> initialPlayers
    ) {
        if (!beginSimulation(sourceDimension, sourceAnchor, destinationDimension,
                destinationAnchor, durationTicks, currentGameTime)) {
            return false;
        }
        playerSnapshots = initialPlayers == null ? List.of() : List.copyOf(initialPlayers);
        playerSnapshotsCaptured = true;
        setDirty();
        return true;
    }

    /**
     * Replaces online passengers with their final virtual-deck positions while
     * retaining snapshots for passengers who disconnected during the flight.
     */
    public void updateOrbitalPlayerSnapshots(
            MinecraftServer server,
            List<ShipPlayerTransfer.Snapshot> latestOnlineSnapshots
    ) {
        Map<UUID, ShipPlayerTransfer.Snapshot> merged = new LinkedHashMap<>();
        for (ShipPlayerTransfer.Snapshot previous : playerSnapshots) {
            ServerPlayer current = server.getPlayerList().getPlayer(previous.playerId());
            boolean stillRidingCapturedVehicle = current != null
                    && previous.vehicleId() != null
                    && current.getVehicle() != null
                    && previous.vehicleId().equals(current.getVehicle().getUUID());
            if (current == null || stillRidingCapturedVehicle) {
                // Vehicle passenger trees remain at their source pose while the
                // replica moves; keep their launch snapshot and reattach them to
                // the cloned vehicle after the dimension transfer.
                merged.put(previous.playerId(), previous);
            }
        }
        if (latestOnlineSnapshots != null) {
            for (ShipPlayerTransfer.Snapshot latest : latestOnlineSnapshots) {
                merged.put(latest.playerId(), latest);
            }
        }
        setPlayerSnapshots(server, List.copyOf(merged.values()));
    }

    public boolean clear(MinecraftServer server) {
        if (transferPending || !pendingPlayerSnapshots.isEmpty()
                || ShipMaterializationSavedData.get(server).isActive()) {
            return false;
        }
        String previousSource = sourceDimension;
        String previousDestination = destinationDimension;
        clear();

        if (previousSource.isBlank()) {
            return true;
        }
        ShipTravelPayload inactive = new ShipTravelPayload(
                false, "", "", 0L, 0L, "IDLE"
        );
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isInDimension(player, previousSource)) {
                ServerPlayNetworking.send(player, inactive);
            }
        }
        return true;
    }

    public void clear() {
        this.hasRecord = false;
        this.active = false;
        this.phase = "IDLE";
        this.sourceDimension = "";
        this.sourceAnchor = BlockPos.ZERO;
        this.destinationDimension = "";
        this.destinationAnchor = BlockPos.ZERO;
        this.startGameTime = 0L;
        this.elapsedTicks = 0L;
        this.durationTicks = 0L;
        this.consecutiveTrips = 0L;
        this.playerSnapshots = List.of();
        this.pendingPlayerSnapshots = List.of();
        this.playerSnapshotsCaptured = false;
        this.sourceEntityIds = List.of();
        this.destinationEntityIds = List.of();
        this.pendingTransfersInFlight.clear();
        this.lastPendingRetryTick = Long.MIN_VALUE;
        this.lastCheckpointSecond = 0L;
        this.lastBroadcastSecond = Long.MIN_VALUE;
        this.transferPending = false;
        setDirty();
    }

    private void tick(MinecraftServer server) {
        retryPendingPlayerTransfers(server);
        if (!hasRecord || !active || durationTicks <= 0L) {
            return;
        }

        boolean wasActive = active;
        String previousPhase = phase;
        long currentElapsed = Math.max(elapsedTicks,
                Math.max(0L, server.overworld().getGameTime() - startGameTime));
        currentElapsed = Math.min(currentElapsed, durationTicks);
        boolean elapsedChanged = currentElapsed != elapsedTicks;
        if (elapsedChanged) {
            elapsedTicks = currentElapsed;
        }

        long currentSecond = elapsedTicks / 20L;
        if (elapsedChanged && currentSecond != lastCheckpointSecond) {
            lastCheckpointSecond = currentSecond;
            setDirty();
        }

        if (currentElapsed >= durationTicks && !"MATERIALIZING".equals(phase)) {
            phase = "MATERIALIZING";
            setDirty();
            server.getPlayerList().broadcastSystemMessage(
                    Component.translatable("message.orbiscraft.ship.travel.materializing"),
                    false
            );
        }

        // Keep progress network traffic to one packet per second, plus phase changes.
        if (wasActive != active || !phase.equals(previousPhase)
                || currentSecond != lastBroadcastSecond) {
            syncNow(server);
        }

        if ("MATERIALIZING".equals(phase)) {
            // ShipReplicaController owns write-ahead recovery and resolves any
            // interrupted copy before this travel record attempts another one.
            if (ShipMaterializationSavedData.get(server).isActive()) {
                return;
            }
            if (transferPending) {
                // Destination chunk loading is asynchronous. If it never finishes,
                // fail closed and leave the source ship untouched.
                if (transferStartedNanos > 0L
                        && System.nanoTime() - transferStartedNanos > 60_000_000_000L) {
                    failTransfer(server, Component.translatable(
                            "message.orbiscraft.ship.travel.transfer_loading_timeout"));
                }
                return;
            }
            startMaterialization(server);
        }
    }

    private void startMaterialization(MinecraftServer server) {
        ServerLevel sourceLevel = findLevel(server, sourceDimension);
        ServerLevel destinationLevel = findLevel(server, destinationDimension);
        if (sourceLevel == null || destinationLevel == null || sourceLevel == destinationLevel) {
            failTransfer(server, Component.translatable(
                    "message.orbiscraft.ship.travel.destination_loading_failed"));
            return;
        }

        long preflightStartedNanos = System.nanoTime();
        OrbisCraft.LOGGER.info(
                "Ship transfer: rebuilding the source snapshot for {} -> {} at {} -> {}.",
                sourceDimension, destinationDimension, sourceAnchor, destinationAnchor
        );
        ShipBlueprint.DestinationPlan plan = ShipBlueprint.prepareDestination(
                sourceLevel,
                sourceAnchor,
                destinationLevel,
                destinationAnchor
        );
        OrbisCraft.LOGGER.info(
                "Ship transfer: source snapshot/preflight finished in {} ms (success={}, chunks={}).",
                (System.nanoTime() - preflightStartedNanos) / 1_000_000L,
                plan.success(),
                plan.requiredChunks().size()
        );
        if (!plan.success()) {
            failTransfer(server, destinationFailureMessage(plan.failure()));
            return;
        }

        transferPending = true;
        transferStartedNanos = System.nanoTime();
        List<ShipPlayerTransfer.Snapshot> aboardPlayers = playerSnapshotsCaptured
                ? playerSnapshots
                : ShipBlueprint.captureAboardPlayers(sourceLevel, sourceAnchor);
        if (!playerSnapshotsCaptured) {
            setPlayerSnapshots(server, aboardPlayers);
        }
        LinkedHashSet<ChunkPos> requiredChunks = new LinkedHashSet<>(plan.requiredChunks());
        for (ShipPlayerTransfer.Snapshot player : aboardPlayers) {
            requiredChunks.add(player.destinationChunk(destinationAnchor));
        }
        List<ChunkPos> ticketedChunks = List.copyOf(requiredChunks);
        pendingDestinationLevel = destinationLevel;
        pendingTicketedChunks = List.copyOf(ticketedChunks);
        long chunkLoadStartedNanos = transferStartedNanos;
        List<CompletableFuture<?>> loading = new ArrayList<>(ticketedChunks.size());
        OrbisCraft.LOGGER.info(
                "Ship transfer: requesting {} destination chunks using temporary tickets.",
                ticketedChunks.size()
        );
        server.getPlayerList().broadcastSystemMessage(
                Component.translatable(
                        "message.orbiscraft.ship.travel.preparing_final_destination",
                        ticketedChunks.size()
                ),
                false
        );
        for (ChunkPos chunkPos : ticketedChunks) {
            loading.add(destinationLevel.getChunkSource().addTicketAndLoadWithRadius(
                    LANDING_TRANSFER_TICKET,
                    chunkPos,
                    0
            ));
        }

        CompletableFuture.allOf(loading.toArray(CompletableFuture[]::new))
                .whenComplete((ignored, error) -> {
                    long chunkLoadMillis = (System.nanoTime() - chunkLoadStartedNanos) / 1_000_000L;
                    server.execute(() -> {
                        try {
                            OrbisCraft.LOGGER.info(
                                    "Ship transfer: destination chunk preparation finished in {} ms (error={}).",
                                    chunkLoadMillis,
                                    error == null ? "none" : error.toString()
                            );
                            if (!hasRecord || !active || !"MATERIALIZING".equals(phase)) {
                                return;
                            }
                            if (error != null) {
                                failTransfer(server, Component.translatable(
                                        "message.orbiscraft.ship.travel.destination_loading_failed"));
                                return;
                            }

                            // The 60-second timeout protects only chunk acquisition.
                            // Once chunks are ready, the durable async write barriers may
                            // legitimately take longer without being mistaken for a load stall.
                            transferStartedNanos = 0L;
                            OrbisCraft.LOGGER.info("Ship transfer: validating the prepared landing area.");
                            ShipBlueprint.DestinationCheck destinationCheck =
                                    ShipBlueprint.validateDestination(
                                            plan,
                                            destinationLevel,
                                            destinationAnchor
                                    );
                            if (!destinationCheck.success()) {
                                failTransfer(server, destinationFailureMessage(destinationCheck.failure()));
                                return;
                            }

                            server.getPlayerList().broadcastSystemMessage(
                                    Component.translatable("message.orbiscraft.ship.travel.destination_ready"),
                                    false
                            );
                            OrbisCraft.LOGGER.info(
                                    "Ship transfer: landing validation passed; starting transaction for {} blocks, {} block entities and {} entities.",
                                    destinationCheck.checkedBlocks(),
                                    destinationCheck.checkedBlockEntities(),
                                    destinationCheck.checkedEntities()
                            );
                            ShipBlueprint.moveAcrossDimensions(
                                    sourceLevel,
                                    sourceAnchor,
                                    destinationLevel,
                                    destinationAnchor
                            ).whenComplete((result, transferError) -> {
                                try {
                                    if (transferError != null) {
                                        OrbisCraft.LOGGER.error(
                                                "Could not finish the asynchronous ship transfer; checking the durable journal for recovery.",
                                                transferError
                                        );
                                        if (!ShipMaterializationSavedData.get(server).isActive()) {
                                            failTransfer(server, Component.translatable(
                                                    "message.orbiscraft.ship.travel.transfer_generic_failure"));
                                        }
                                    } else if (!result.success()) {
                                        if (!ShipMaterializationSavedData.get(server).isActive()) {
                                            failTransfer(server, destinationFailureMessage(result.failure()));
                                        } else {
                                            OrbisCraft.LOGGER.warn(
                                                    "Ship transfer ended with an active recovery journal; the original ship is retained until recovery completes."
                                            );
                                        }
                                    } else if (active) {
                                        ShipMaterializationSavedData journal =
                                                ShipMaterializationSavedData.get(server);
                                        markCrossDimensionTransferCommitted(
                                                server,
                                                sourceLevel,
                                                destinationLevel,
                                                sourceDimension,
                                                sourceAnchor,
                                                destinationDimension,
                                                destinationAnchor,
                                                result.copiedBlocks(),
                                                result.copiedBlockEntities(),
                                                result.copiedEntities(),
                                                aboardPlayers,
                                                journal.sourceEntityIds(),
                                                journal.destinationEntityIds()
                                        );
                                        journal.clear();
                                        server.getDataStorage().saveAndJoin();
                                    }
                                } catch (RuntimeException exception) {
                                    OrbisCraft.LOGGER.error(
                                            "Could not finalize the asynchronous ship transfer.",
                                            exception
                                    );
                                    if (!ShipMaterializationSavedData.get(server).isActive()) {
                                        failTransfer(server, Component.translatable(
                                                "message.orbiscraft.ship.travel.transfer_generic_failure"));
                                    }
                                } finally {
                                    releasePendingTickets();
                                    transferPending = false;
                                    transferStartedNanos = 0L;
                                }
                            });
                        } catch (RuntimeException exception) {
                            OrbisCraft.LOGGER.error("Could not start the ship transfer transaction", exception);
                            if (!ShipMaterializationSavedData.get(server).isActive()) {
                                failTransfer(server, Component.translatable(
                                        "message.orbiscraft.ship.travel.transfer_generic_failure"));
                            }
                            releasePendingTickets();
                            transferPending = false;
                            transferStartedNanos = 0L;
                        }
                    });
                });
    }

    private void failTransfer(MinecraftServer server, Component reason) {
        if (!active) {
            return;
        }
        releasePendingTickets();
        active = false;
        phase = "FAILED";
        consecutiveTrips = 0L;
        playerSnapshots = List.of();
        playerSnapshotsCaptured = false;
        sourceEntityIds = List.of();
        destinationEntityIds = List.of();
        transferPending = false;
        transferStartedNanos = 0L;
        setDirty();
        server.getDataStorage().saveAndJoin();
        syncNow(server);
        server.getPlayerList().broadcastSystemMessage(
                Component.translatable("message.orbiscraft.ship.travel.transfer_failed", reason),
                false
        );
    }

    private void releasePendingTickets() {
        ServerLevel destinationLevel = pendingDestinationLevel;
        if (destinationLevel != null) {
            for (ChunkPos chunkPos : pendingTicketedChunks) {
                destinationLevel.getChunkSource().removeTicketWithRadius(
                        LANDING_TRANSFER_TICKET,
                        chunkPos,
                        0
                );
            }
        }
        pendingTicketedChunks = List.of();
        pendingDestinationLevel = null;
    }

    /**
     * Completes a cross-dimension trip and its passenger manifest as one
     * idempotent recovery step. The ship commit is already durable when called.
     */
    public void markCrossDimensionTransferCommitted(
            MinecraftServer server,
            ServerLevel sourceLevel,
            ServerLevel destinationLevel,
            String committedSourceDimension,
            BlockPos committedSourceAnchor,
            String committedDestinationDimension,
            BlockPos committedDestinationAnchor,
            int copiedBlocks,
            int copiedBlockEntities,
            int copiedEntities,
            List<ShipPlayerTransfer.Snapshot> capturedPlayers,
            List<UUID> committedSourceEntityIds,
            List<UUID> committedDestinationEntityIds
    ) {
        if (!hasRecord
                || "COMPLETE".equals(phase)
                || !sourceDimension.equals(committedSourceDimension)
                || !sourceAnchor.equals(committedSourceAnchor)
                || !destinationDimension.equals(committedDestinationDimension)
                || !destinationAnchor.equals(committedDestinationAnchor)) {
            return;
        }

        List<ShipPlayerTransfer.Snapshot> snapshots = capturedPlayers == null
                ? playerSnapshots
                : List.copyOf(capturedPlayers);
        sourceEntityIds = committedSourceEntityIds == null ? List.of() : List.copyOf(committedSourceEntityIds);
        destinationEntityIds = committedDestinationEntityIds == null
                ? List.of()
                : List.copyOf(committedDestinationEntityIds);

        ShipPlayerTransfer.TransferResult transfer = ShipPlayerTransfer.transfer(
                server,
                sourceLevel,
                destinationLevel,
                destinationAnchor,
                snapshots,
                sourceEntityIds,
                destinationEntityIds
        );
        Set<UUID> arrived = Set.copyOf(transfer.playerIds());
        pendingPlayerSnapshots = snapshots.stream()
                .filter(snapshot -> !arrived.contains(snapshot.playerId()))
                .toList();
        playerSnapshots = List.of();
        playerSnapshotsCaptured = false;

        active = false;
        phase = "COMPLETE";
        transferPending = false;
        completedTrips++;
        consecutiveTrips++;
        setDirty();

        // Persist completion and any offline occupants before clearing the
        // materialization journal. A crash in between safely replays this marker.
        server.getDataStorage().saveAndJoin();
        syncNow(server);
        sendArrivalCinematic(server, transfer.playerIds());
        server.getPlayerList().broadcastSystemMessage(
                Component.translatable(
                        "message.orbiscraft.ship.travel.transfer_complete",
                        copiedBlocks,
                        copiedBlockEntities,
                        copiedEntities,
                        destinationDimension,
                        transfer.count()
                ),
                false
        );

        OrbisCraft.LOGGER.info(
                "Ship travel recovery: committed trip {} with {} arrived players and {} pending offline occupants.",
                completedTrips,
                transfer.count(),
                pendingPlayerSnapshots.size()
        );
    }

    private void sendArrivalCinematic(MinecraftServer server, List<UUID> arrivedIds) {
        ShipTravelPayload arrivalPayload = new ShipTravelPayload(
                false,
                sourceDimension,
                destinationDimension,
                elapsedTicks,
                durationTicks,
                "ARRIVAL"
        );
        for (UUID playerId : arrivedIds) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player != null && isInDimension(player, destinationDimension)) {
                ServerPlayNetworking.send(player, arrivalPayload);
            }
        }
    }

    /** Retries persisted offline occupants once they reconnect or recover from a partial transfer. */
    private void retryPendingPlayerTransfers(MinecraftServer server) {
        if (pendingPlayerSnapshots.isEmpty() || active || !"COMPLETE".equals(phase)) {
            return;
        }
        long now = server.overworld().getGameTime();
        if (lastPendingRetryTick != Long.MIN_VALUE && now - lastPendingRetryTick < 20L) {
            return;
        }
        lastPendingRetryTick = now;

        ServerLevel sourceLevel = findLevel(server, sourceDimension);
        ServerLevel destinationLevel = findLevel(server, destinationDimension);
        if (sourceLevel == null || destinationLevel == null) {
            return;
        }

        for (ShipPlayerTransfer.Snapshot snapshot : List.copyOf(pendingPlayerSnapshots)) {
            ServerPlayer player = server.getPlayerList().getPlayer(snapshot.playerId());
            if (player == null) {
                continue;
            }
            if (player.level() == destinationLevel) {
                removePendingPlayer(snapshot.playerId(), server);
                continue;
            }
            if (player.level() != sourceLevel || !pendingTransfersInFlight.add(snapshot.playerId())) {
                continue;
            }

            ChunkPos destinationChunk = snapshot.destinationChunk(destinationAnchor);
            try {
                destinationLevel.getChunkSource().addTicketAndLoadWithRadius(
                        LANDING_TRANSFER_TICKET,
                        destinationChunk,
                        1
                ).whenComplete((ignored, error) -> server.execute(() -> {
                    try {
                        if (error != null) {
                            OrbisCraft.LOGGER.warn(
                                    "Could not load the destination chunk to resume player transfer {}.",
                                    snapshot.playerId(),
                                    error
                            );
                            return;
                        }

                        ServerPlayer currentPlayer = server.getPlayerList().getPlayer(snapshot.playerId());
                        if (currentPlayer == null) {
                            return;
                        }
                        if (currentPlayer.level() == destinationLevel) {
                            removePendingPlayer(snapshot.playerId(), server);
                            return;
                        }
                        if (currentPlayer.level() != sourceLevel) {
                            return;
                        }

                        ShipPlayerTransfer.TransferResult result = ShipPlayerTransfer.transfer(
                                server,
                                sourceLevel,
                                destinationLevel,
                                destinationAnchor,
                                List.of(snapshot),
                                sourceEntityIds,
                                destinationEntityIds
                        );
                        if (result.playerIds().contains(snapshot.playerId())) {
                            removePendingPlayer(snapshot.playerId(), server);
                            sendArrivalCinematic(server, result.playerIds());
                            server.getDataStorage().saveAndJoin();
                        }
                    } catch (RuntimeException exception) {
                        OrbisCraft.LOGGER.error(
                                "Could not resume the persisted ship passenger transfer for {}.",
                                snapshot.playerId(),
                                exception
                        );
                    } finally {
                        pendingTransfersInFlight.remove(snapshot.playerId());
                        destinationLevel.getChunkSource().removeTicketWithRadius(
                                LANDING_TRANSFER_TICKET,
                                destinationChunk,
                                1
                        );
                    }
                }));
            } catch (RuntimeException exception) {
                pendingTransfersInFlight.remove(snapshot.playerId());
                OrbisCraft.LOGGER.error(
                        "Could not schedule destination chunk loading for pending passenger {}.",
                        snapshot.playerId(),
                        exception
                );
            }
        }
    }

    private void removePendingPlayer(UUID playerId, MinecraftServer server) {
        List<ShipPlayerTransfer.Snapshot> remaining = pendingPlayerSnapshots.stream()
                .filter(snapshot -> !snapshot.playerId().equals(playerId))
                .toList();
        if (remaining.size() == pendingPlayerSnapshots.size()) {
            return;
        }
        pendingPlayerSnapshots = remaining;
        pendingTransfersInFlight.remove(playerId);
        if (pendingPlayerSnapshots.isEmpty()) {
            sourceEntityIds = List.of();
            destinationEntityIds = List.of();
        }
        setDirty();
        server.getDataStorage().saveAndJoin();
    }

    private void checkpointForShutdown(MinecraftServer server) {
        if (hasRecord && active && durationTicks > 0L) {
            long now = server.overworld().getGameTime();
            long currentElapsed = Math.max(elapsedTicks, Math.max(0L, now - startGameTime));
            elapsedTicks = Math.min(currentElapsed, durationTicks);
            if (elapsedTicks >= durationTicks) {
                phase = "MATERIALIZING";
            }
            setDirty();
        }
        server.getDataStorage().saveAndJoin();
    }

    /**
     * Called only after the destination copy has been verified and the original
     * source has been removed. The status is saved before the materialization
     * journal is cleared, so a restart cannot strand a completed transfer.
     */
    public void markTransferCommitted(
            MinecraftServer server,
            String committedSourceDimension,
            BlockPos committedSourceAnchor,
            String committedDestinationDimension,
            BlockPos committedDestinationAnchor,
            int copiedBlocks,
            int copiedBlockEntities,
            int copiedEntities,
            List<java.util.UUID> transferredPlayerIds
    ) {
        if (!hasRecord
                || !sourceDimension.equals(committedSourceDimension)
                || !sourceAnchor.equals(committedSourceAnchor)
                || !destinationDimension.equals(committedDestinationDimension)
                || !destinationAnchor.equals(committedDestinationAnchor)) {
            return;
        }

        active = false;
        phase = "COMPLETE";
        transferPending = false;
        setDirty();
        syncNow(server);
        List<java.util.UUID> arrivedIds = transferredPlayerIds == null
                ? List.of()
                : List.copyOf(transferredPlayerIds);
        ShipTravelPayload arrivalPayload = new ShipTravelPayload(
                false,
                sourceDimension,
                destinationDimension,
                elapsedTicks,
                durationTicks,
                "ARRIVAL"
        );
        for (java.util.UUID playerId : arrivedIds) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player != null && isInDimension(player, destinationDimension)) {
                ServerPlayNetworking.send(player, arrivalPayload);
            }
        }
        server.getPlayerList().broadcastSystemMessage(
                Component.translatable(
                        "message.orbiscraft.ship.travel.transfer_complete",
                        copiedBlocks,
                        copiedBlockEntities,
                        copiedEntities,
                        destinationDimension,
                        arrivedIds.size()
                ),
                false
        );
    }

    private Component destinationFailureMessage(ShipBlueprint.Failure failure) {
        return Component.translatable(switch (failure) {
            case NO_PILOT_SEAT -> "message.orbiscraft.ship.travel.no_seat";
            case NO_THRUSTERS -> "message.orbiscraft.ship.launch.no_thrusters";
            case NO_ANCHOR -> "message.orbiscraft.ship.travel.no_anchor";
            case UNLOADED_CHUNK -> "message.orbiscraft.ship.travel.destination_unloaded";
            case SOURCE_UNLOADED_CHUNK -> "message.orbiscraft.ship.travel.source_unloaded";
            case DESTINATION_TOO_MANY_CHUNKS -> "message.orbiscraft.ship.travel.destination_too_many_chunks";
            case TOO_LARGE -> "message.orbiscraft.ship.travel.ship_too_large";
            case TOO_MANY_ENTITIES -> "message.orbiscraft.ship.travel.ship_too_many_entities";
            case TARGET_OUT_OF_BOUNDS -> "message.orbiscraft.ship.travel.destination_out_of_bounds";
            case TARGET_OCCUPIED -> "message.orbiscraft.ship.travel.destination_occupied";
            case ENTITY_OUT_OF_BOUNDS -> "message.orbiscraft.ship.travel.destination_entity_out_of_bounds";
            case BLOCK_ENTITY_RESTORE_FAILED, ENTITY_LOAD_FAILED, PLACEMENT_FAILED, NONE ->
                    "message.orbiscraft.ship.travel.preflight_failed";
        });
    }

    private static ServerLevel findLevel(MinecraftServer server, String dimension) {
        for (ServerLevel candidate : server.getAllLevels()) {
            if (candidate.dimension().identifier().toString().equals(dimension)) {
                return candidate;
            }
        }
        return null;
    }

    /** Sends the current saved travel state to everyone aboard the source dimension. */
    public void syncNow(MinecraftServer server) {
        if (!hasRecord) {
            return;
        }
        // Players left behind in the source world must only clear the travel HUD.
        // The arrival cinematic is sent separately to the exact UUIDs transferred.
        ShipTravelPayload payload = "COMPLETE".equals(phase)
                ? new ShipTravelPayload(false, "", "", 0L, 0L, "IDLE")
                : new ShipTravelPayload(
                        active,
                        sourceDimension,
                        destinationDimension,
                        elapsedTicks,
                        durationTicks,
                        phase
                );
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isInDimension(player, sourceDimension)) {
                ServerPlayNetworking.send(player, payload);
            }
        }
        lastBroadcastSecond = elapsedTicks / 20L;
    }

    private void sendToPlayer(ServerPlayer player) {
        if (hasRecord && active && isInDimension(player, sourceDimension)) {
            ServerPlayNetworking.send(player, new ShipTravelPayload(
                    true,
                    sourceDimension,
                    destinationDimension,
                    elapsedTicks,
                    durationTicks,
                    phase
            ));
        }
    }

    private static boolean isInDimension(ServerPlayer player, String dimension) {
        return dimension.equals(player.level().dimension().identifier().toString());
    }

    public boolean hasRecord() {
        return hasRecord;
    }

    public List<ShipPlayerTransfer.Snapshot> playerSnapshots() {
        return playerSnapshots;
    }

    public boolean hasCapturedPlayerSnapshots() {
        return playerSnapshotsCaptured;
    }

    public long getCompletedTrips() {
        return completedTrips;
    }

    public int getPendingPlayerTransfers() {
        return pendingPlayerSnapshots.size();
    }

    public long getConsecutiveTrips() {
        return consecutiveTrips;
    }

    public boolean isActive() {
        return active;
    }

    public String getPhase() {
        return phase;
    }

    public String getSourceDimension() {
        return sourceDimension;
    }

    public BlockPos getSourceAnchor() {
        return sourceAnchor;
    }

    public String getDestinationDimension() {
        return destinationDimension;
    }

    public BlockPos getDestinationAnchor() {
        return destinationAnchor;
    }

    public long getElapsedTicks() {
        return elapsedTicks;
    }

    public long getDurationTicks() {
        return durationTicks;
    }

    public long getElapsedSeconds() {
        return elapsedTicks / 20L;
    }

    public long getDurationSeconds() {
        return durationTicks / 20L;
    }

    public int getProgressPercent() {
        if (durationTicks <= 0L) {
            return 0;
        }
        return (int) Math.min(100L, elapsedTicks * 100L / durationTicks);
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> get(server).tick(server));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> get(server).checkpointForShutdown(server));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ShipTravelSavedData data = get(server);
            data.tick(server);
            data.sendToPlayer(handler.getPlayer());
            if (data.hasRecord && data.active && isInDimension(handler.getPlayer(), data.sourceDimension)) {
                handler.getPlayer().sendSystemMessage(
                        Component.translatable(
                                "message.orbiscraft.ship.travel.resumed",
                                data.destinationDimension,
                                data.getElapsedSeconds(),
                                data.getDurationSeconds(),
                                data.getProgressPercent()
                        )
                );
            }
        });
    }
}
