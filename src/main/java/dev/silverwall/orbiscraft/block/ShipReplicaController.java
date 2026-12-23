package dev.silverwall.orbiscraft.block;

import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.WeakHashMap;

import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;

/**
 * Controls the visual ship replica and its synchronized ascent.
 *
 * An ascent record is persisted before the animation starts. Since the live
 * ship is not modified until the final materialization tick, a restart can
 * safely rebuild the replica from the original structure.
 */
public final class ShipReplicaController {
    private static final Map<MinecraftServer, ShipReplicaPayload> ACTIVE = new WeakHashMap<>();
    private static final Map<MinecraftServer, List<BlockPos>> ASCENT_THRUSTERS = new WeakHashMap<>();
    private static final Map<MinecraftServer, Long> NEXT_RECOVERY_ATTEMPT = new WeakHashMap<>();
    private static final Map<MinecraftServer, Boolean> RECOVERY_CLOCK_REBASED = new WeakHashMap<>();
    private static final long RECOVERY_RETRY_INTERVAL_TICKS = 20L;

    private ShipReplicaController() {
    }

    public static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ShipBlueprint.MaterializationRecovery recovery = ShipBlueprint.recoverMaterialization(server);
            if (recovery == ShipBlueprint.MaterializationRecovery.WAITING
                    || recovery == ShipBlueprint.MaterializationRecovery.CROSS_DIMENSION_COMMITTED) {
                return;
            }
            if (recovery == ShipBlueprint.MaterializationRecovery.COMMITTED) {
                stopAfterLanding(server);
                handler.getPlayer().sendSystemMessage(Component.translatable(
                        "message.orbiscraft.ship.ascent.materialization_recovered"));
                return;
            }
            restorePersistedAscent(server);
            ShipReplicaPayload payload = ACTIVE.get(server);
            if (payload != null) {
                if (handler.getPlayer().level() instanceof ServerLevel playerLevel) {
                    ShipCollisionManager.synchronizeJoiningPlayer(playerLevel, handler.getPlayer());
                }
                sendIfSupported(handler.getPlayer(), payload);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(ShipReplicaController::prepareRecoveryClock);
        ServerLifecycleEvents.SERVER_STOPPING.register(ShipReplicaController::flushProgressOnShutdown);
        ServerTickEvents.END_SERVER_TICK.register(ShipReplicaController::tickAscent);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            ACTIVE.remove(server);
            ASCENT_THRUSTERS.remove(server);
            NEXT_RECOVERY_ATTEMPT.remove(server);
            RECOVERY_CLOCK_REBASED.remove(server);
            ShipCollisionManager.stopServer(server);
            // The durable journal is intentionally retained only while an ascent is active.
        });
    }

    public static int start(
            ServerLevel sourceLevel,
            BlockPos sourceAnchor,
            List<ShipBlueprint.ReplicaBlock> capturedBlocks,
            List<UUID> capturedEntities
    ) {
        List<ShipReplicaPayload.BlockEntry> entries = capturedBlocks.stream()
                .map(block -> new ShipReplicaPayload.BlockEntry(block.relativePos(), block.state()))
                .toList();
        ShipReplicaPayload payload = new ShipReplicaPayload(
                true,
                sourceLevel.dimension().identifier().toString(),
                sourceAnchor,
                entries,
                capturedEntities,
                false,
                0L,
                0,
                0.0
        );

        MinecraftServer server = sourceLevel.getServer();
        if (ShipAscentSavedData.get(server).isActive()
                || ShipMaterializationSavedData.get(server).isActive()) {
            return -1;
        }
        ACTIVE.put(server, payload);
        ASCENT_THRUSTERS.remove(server);
        return broadcast(server, payload);
    }

    /**
     * Starts one server-clocked visual ascent and persists its restart journal
     * before exposing the animation to clients.
     */
    public static int startAscent(
            ServerLevel sourceLevel,
            BlockPos sourceAnchor,
            List<ShipBlueprint.ReplicaBlock> capturedBlocks,
            List<UUID> capturedEntities,
            List<BlockPos> thrusters,
            int durationTicks,
            int ascentHeight,
            String shipFingerprint
    ) {
        return startAscentInternal(sourceLevel, sourceAnchor, capturedBlocks, capturedEntities,
                thrusters, durationTicks, ascentHeight, shipFingerprint, false);
    }

    public static int startOrbitalAscent(
            ServerLevel sourceLevel,
            BlockPos sourceAnchor,
            List<ShipBlueprint.ReplicaBlock> capturedBlocks,
            List<UUID> capturedEntities,
            List<BlockPos> thrusters,
            int durationTicks,
            int ascentHeight,
            String shipFingerprint
    ) {
        return startAscentInternal(sourceLevel, sourceAnchor, capturedBlocks, capturedEntities,
                thrusters, durationTicks, ascentHeight, shipFingerprint, true);
    }

    private static int startAscentInternal(
            ServerLevel sourceLevel,
            BlockPos sourceAnchor,
            List<ShipBlueprint.ReplicaBlock> capturedBlocks,
            List<UUID> capturedEntities,
            List<BlockPos> thrusters,
            int durationTicks,
            int ascentHeight,
            String shipFingerprint,
            boolean orbitalTransfer
    ) {
        MinecraftServer server = sourceLevel.getServer();
        ShipAscentSavedData savedData = ShipAscentSavedData.get(server);
        if (ACTIVE.containsKey(server) || savedData.isActive()
                || ShipMaterializationSavedData.get(server).isActive()
                || capturedBlocks.isEmpty() || thrusters.isEmpty()
                || durationTicks < 20 || ascentHeight <= 0
                || shipFingerprint == null || shipFingerprint.isBlank()) {
            return -1;
        }

        long startGameTime = sourceLevel.getGameTime();
        if (!savedData.begin(
                sourceLevel.dimension().identifier().toString(),
                sourceAnchor,
                startGameTime,
                durationTicks,
                ascentHeight,
                shipFingerprint,
                capturedEntities,
                orbitalTransfer
        )) {
            return -1;
        }

        RECOVERY_CLOCK_REBASED.put(server, true);
        // Make the initial journal durable before any client starts the animation.
        server.getDataStorage().saveAndJoin();

        return activateAscent(
                server,
                sourceLevel,
                sourceAnchor,
                capturedBlocks,
                capturedEntities,
                thrusters,
                startGameTime,
                durationTicks,
                ascentHeight
        );
    }

    private static int activateAscent(
            MinecraftServer server,
            ServerLevel sourceLevel,
            BlockPos sourceAnchor,
            List<ShipBlueprint.ReplicaBlock> capturedBlocks,
            List<UUID> capturedEntities,
            List<BlockPos> thrusters,
            long startGameTime,
            int durationTicks,
            int ascentHeight
    ) {
        List<ShipReplicaPayload.BlockEntry> entries = capturedBlocks.stream()
                .map(block -> new ShipReplicaPayload.BlockEntry(block.relativePos(), block.state()))
                .toList();
        ShipReplicaPayload payload = new ShipReplicaPayload(
                true,
                sourceLevel.dimension().identifier().toString(),
                sourceAnchor,
                entries,
                capturedEntities,
                true,
                startGameTime,
                durationTicks,
                ascentHeight
        );

        ACTIVE.put(server, payload);
        ShipCollisionManager.startServer(
                server,
                payload,
                ShipAscentSavedData.get(server).elapsedTicks()
        );
        ASCENT_THRUSTERS.put(server, thrusters.stream().map(BlockPos::immutable).toList());
        NEXT_RECOVERY_ATTEMPT.remove(server);
        return broadcast(server, payload);
    }

    public static boolean stop(MinecraftServer server) {
        return stop(server, true);
    }

    private static boolean stopAfterLanding(MinecraftServer server) {
        return stop(server, false);
    }

    private static boolean stop(MinecraftServer server, boolean returnPlayersToSource) {
        // Do not discard an in-flight write-ahead journal. Its recovery must
        // either finish the durable destination or roll back before stopping.
        if (ShipMaterializationSavedData.get(server).isActive()) {
            return false;
        }
        ShipReplicaPayload previous = ACTIVE.remove(server);
        if (returnPlayersToSource) {
            ShipCollisionManager.cancelServer(server);
        } else {
            ShipCollisionManager.stopServer(server);
        }
        ASCENT_THRUSTERS.remove(server);
        NEXT_RECOVERY_ATTEMPT.remove(server);

        RECOVERY_CLOCK_REBASED.remove(server);
        ShipAscentSavedData savedData = ShipAscentSavedData.get(server);
        boolean hadSavedAscent = savedData.isActive();
        String dimension = previous != null
                ? previous.dimension()
                : savedData.sourceDimension();
        BlockPos anchor = previous != null ? previous.anchor() : savedData.sourceAnchor();
        savedData.clear();
        server.getDataStorage().saveAndJoin();

        if (previous == null && !hadSavedAscent) {
            return false;
        }

        broadcast(server, new ShipReplicaPayload(
                false,
                dimension,
                anchor,
                List.of(),
                List.of(),
                false,
                0L,
                0,
                0.0
        ));
        return true;
    }

    private static int broadcast(MinecraftServer server, ShipReplicaPayload payload) {
        int recipients = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (sendIfSupported(player, payload)) {
                recipients++;
            }
        }
        return recipients;
    }

    private static void tickAscent(MinecraftServer server) {
        ShipBlueprint.MaterializationRecovery recovery = ShipBlueprint.recoverMaterialization(server);
        if (recovery == ShipBlueprint.MaterializationRecovery.WAITING) {
            return;
        }
        if (recovery == ShipBlueprint.MaterializationRecovery.CROSS_DIMENSION_COMMITTED) {
            ShipAscentSavedData completedAscent = ShipAscentSavedData.get(server);
            if (completedAscent.isActive() && completedAscent.orbitalTransfer()) {
                stopAfterLanding(server);
                server.getPlayerList().broadcastSystemMessage(
                        Component.translatable("message.orbiscraft.ship.ascent.orbital_arrival_recovered"),
                        false
                );
            }
            return;
        }
        if (recovery == ShipBlueprint.MaterializationRecovery.COMMITTED) {
            stopAfterLanding(server);
            server.getPlayerList().broadcastSystemMessage(
                    Component.translatable("message.orbiscraft.ship.ascent.materialization_recovered"),
                    false
            );
            return;
        }

        ShipAscentSavedData savedData = ShipAscentSavedData.get(server);
        if (savedData.isActive()) {
            ServerLevel clockLevel = findLevel(server, savedData.sourceDimension());
            if (clockLevel != null) {
                ensureRecoveryClock(server, savedData, clockLevel);
                if (savedData.advance(clockLevel.getGameTime())) {
                    // Persist each elapsed second so a normal restart keeps the exact ascent position.
                    server.getDataStorage().saveAndJoin();
                }
            }
        }

        ShipReplicaPayload payload = ACTIVE.get(server);
        if (payload == null || !payload.ascentActive()) {
            restorePersistedAscent(server);
            payload = ACTIVE.get(server);
        }
        List<BlockPos> thrusters = ASCENT_THRUSTERS.get(server);
        if (payload == null || !payload.ascentActive() || thrusters == null) {
            return;
        }

        ServerLevel sourceLevel = findLevel(server, payload.dimension());
        if (sourceLevel == null) {
            return;
        }

        long elapsedTicks = savedData.isActive()
                ? savedData.elapsedTicks()
                : Math.max(0L, sourceLevel.getGameTime() - payload.ascentStartGameTime());

        // Keep physical collision and standing players synchronized with the same
        // eased progress used by the client-side visual replica.
        ShipCollisionManager.updateServer(server, sourceLevel, elapsedTicks);

        if (elapsedTicks >= payload.ascentDurationTicks()) {
            if (savedData.orbitalTransfer()) {
                ShipTravelSavedData travelData = ShipTravelSavedData.get(server);
                if (!savedData.landingPrepared()) {
                    if (!travelData.hasRecord()
                            || !travelData.isActive()
                            || !payload.dimension().equals(travelData.getSourceDimension())
                            || !payload.anchor().equals(travelData.getSourceAnchor())) {
                        server.getPlayerList().broadcastSystemMessage(
                                Component.translatable("message.orbiscraft.ship.ascent.orbital_travel_record_missing"),
                                false
                        );
                        stop(server);
                        return;
                    }

                    BlockPos virtualAnchor = payload.anchor().above((int) Math.round(payload.ascentHeight()));
                    Map<UUID, ShipPlayerTransfer.Snapshot> finalPassengerManifest = new LinkedHashMap<>();
                    // Include passengers that the client-side moving-deck collider synchronized
                    // to orbital height and passengers still mounted on source-pose vehicle trees.
                    for (ShipPlayerTransfer.Snapshot snapshot :
                            ShipBlueprint.captureAboardPlayers(sourceLevel, payload.anchor())) {
                        finalPassengerManifest.put(snapshot.playerId(), snapshot);
                    }
                    for (ShipPlayerTransfer.Snapshot snapshot :
                            ShipBlueprint.captureAboardPlayersAtVirtualAnchor(
                                    sourceLevel,
                                    payload.anchor(),
                                    virtualAnchor
                            )) {
                        finalPassengerManifest.put(snapshot.playerId(), snapshot);
                    }
                    travelData.updateOrbitalPlayerSnapshots(
                            server,
                            List.copyOf(finalPassengerManifest.values())
                    );
                    // Vehicle trees are restored to their durable source pose only after the
                    // final moving-deck passenger manifest has been saved.
                    ShipCollisionManager.prepareEntitiesForLanding(server);
                    savedData.markLandingPrepared();
                    server.getDataStorage().saveAndJoin();
                }

                if ("COMPLETE".equals(travelData.getPhase())) {
                    stopAfterLanding(server);
                    server.getPlayerList().broadcastSystemMessage(
                            Component.translatable("message.orbiscraft.ship.ascent.orbital_arrived"),
                            false
                    );
                } else if ("FAILED".equals(travelData.getPhase()) || !travelData.hasRecord()) {
                    stop(server);
                    server.getPlayerList().broadcastSystemMessage(
                            Component.translatable("message.orbiscraft.ship.ascent.orbital_transfer_failed"),
                            false
                    );
                }
                // ShipTravelSavedData owns the destination chunk loading, cinematic
                // transition, write-ahead materialization and player teleport.
                return;
            }

            ShipCollisionManager.prepareEntitiesForLanding(server);
            ShipBlueprint.CopyResult moved = ShipBlueprint.moveVertically(
                    sourceLevel,
                    payload.anchor(),
                    (int) Math.round(payload.ascentHeight())
            );

            // The transactional journal may remain active when a crash-recovery
            // precondition cannot yet be satisfied. Never clear the ascent record
            // while the materialization transaction is unresolved.
            if (ShipMaterializationSavedData.get(server).isActive()
                    || moved.failure() == ShipBlueprint.Failure.UNLOADED_CHUNK
                    || moved.failure() == ShipBlueprint.Failure.SOURCE_UNLOADED_CHUNK) {
                return;
            }

            if (moved.success()) {
                stopAfterLanding(server);
            } else {
                stop(server);
            }
            if (moved.success()) {
                server.getPlayerList().broadcastSystemMessage(
                        Component.translatable(
                                "message.orbiscraft.ship.ascent.completed",
                                moved.copiedBlocks(),
                                moved.copiedBlockEntities(),
                                moved.copiedEntities()
                        ),
                        false
                );
            } else {
                String reasonKey = switch (moved.failure()) {
                    case TARGET_OCCUPIED -> "message.orbiscraft.ship.ascent.destination_occupied";
                    case TARGET_OUT_OF_BOUNDS, ENTITY_OUT_OF_BOUNDS ->
                            "message.orbiscraft.ship.ascent.destination_out_of_bounds";
                    case UNLOADED_CHUNK, SOURCE_UNLOADED_CHUNK ->
                            "message.orbiscraft.ship.ascent.destination_unloaded";
                    case BLOCK_ENTITY_RESTORE_FAILED ->
                            "message.orbiscraft.ship.ascent.block_entity_failed";
                    case ENTITY_LOAD_FAILED ->
                            "message.orbiscraft.ship.ascent.entity_failed";
                    default -> "message.orbiscraft.ship.ascent.transfer_failed";
                };
                server.getPlayerList().broadcastSystemMessage(
                        Component.translatable(
                                "message.orbiscraft.ship.ascent.transfer_failed",
                                Component.translatable(reasonKey)
                        ),
                        false
                );
            }
            return;
        }

        if ((elapsedTicks & 1L) != 0L) {
            return;
        }

        double easedProgress = ShipAscentCurve.easedProgress(
                elapsedTicks,
                payload.ascentDurationTicks()
        );
        double lift = payload.ascentHeight() * easedProgress;

        for (BlockPos thruster : thrusters) {
            if (!sourceLevel.hasChunkAt(thruster)) {
                continue;
            }
            double x = thruster.getX() + 0.5;
            double y = thruster.getY() - 0.12 + lift;
            double z = thruster.getZ() + 0.5;
            sourceLevel.sendParticles(ParticleTypes.FLAME, x, y, z,
                    5, 0.13, 0.16, 0.13, 0.025);
            sourceLevel.sendParticles(ParticleTypes.SMOKE, x, y - 0.12, z,
                    3, 0.10, 0.12, 0.10, 0.008);
        }
    }

    private static void prepareRecoveryClock(MinecraftServer server) {
        ShipAscentSavedData savedData = ShipAscentSavedData.get(server);
        if (!savedData.isActive()) {
            return;
        }
        ServerLevel sourceLevel = findLevel(server, savedData.sourceDimension());
        if (sourceLevel != null) {
            ensureRecoveryClock(server, savedData, sourceLevel);
        }
    }

    private static void ensureRecoveryClock(
            MinecraftServer server,
            ShipAscentSavedData savedData,
            ServerLevel sourceLevel
    ) {
        if (RECOVERY_CLOCK_REBASED.containsKey(server)) {
            return;
        }
        savedData.resumeAt(sourceLevel.getGameTime());
        RECOVERY_CLOCK_REBASED.put(server, true);
        server.getDataStorage().saveAndJoin();
    }

    private static void flushProgressOnShutdown(MinecraftServer server) {
        ShipAscentSavedData savedData = ShipAscentSavedData.get(server);
        if (!savedData.isActive()) {
            server.getDataStorage().saveAndJoin();
            return;
        }

        ServerLevel sourceLevel = findLevel(server, savedData.sourceDimension());
        if (sourceLevel != null) {
            ensureRecoveryClock(server, savedData, sourceLevel);
            savedData.advance(sourceLevel.getGameTime());
        }
        ShipCollisionManager.prepareForServerShutdown(server);
        savedData.forceCheckpoint();
        server.getDataStorage().saveAndJoin();
    }

    /**
     * Rebuilds the client snapshot only when the source structure still exactly
     * matches the saved fingerprint and the final landing area remains valid.
     * Unloaded chunks are retried later without being force-loaded.
     */
    private static boolean restorePersistedAscent(MinecraftServer server) {
        ShipAscentSavedData savedData = ShipAscentSavedData.get(server);
        if (!savedData.isActive()) {
            return false;
        }

        ShipReplicaPayload current = ACTIVE.get(server);
        if (current != null && current.ascentActive()) {
            return true;
        }

        long now = server.overworld().getGameTime();
        Long nextAttempt = NEXT_RECOVERY_ATTEMPT.get(server);
        if (nextAttempt != null && now < nextAttempt) {
            return false;
        }
        NEXT_RECOVERY_ATTEMPT.put(server, now + RECOVERY_RETRY_INTERVAL_TICKS);

        ServerLevel sourceLevel = findLevel(server, savedData.sourceDimension());
        if (sourceLevel == null) {
            return false;
        }
        if (savedData.orbitalTransfer()) {
            ShipTravelSavedData travelData = ShipTravelSavedData.get(server);
            BlockPos expectedDestination = new BlockPos(
                    savedData.sourceAnchor().getX(),
                    1500,
                    savedData.sourceAnchor().getZ()
            );
            if (!travelData.hasRecord()
                    || !savedData.sourceDimension().equals(travelData.getSourceDimension())
                    || !savedData.sourceAnchor().equals(travelData.getSourceAnchor())
                    || !"orbiscraft:space".equals(travelData.getDestinationDimension())
                    || !expectedDestination.equals(travelData.getDestinationAnchor())) {
                abortRecoveredAscent(server, "message.orbiscraft.ship.ascent.orbital_travel_record_missing");
                return false;
            }
        }
        ensureRecoveryClock(server, savedData, sourceLevel);
        if (ShipCollisionManager.restorePersistedTrackedEntitiesToSource(sourceLevel, savedData)) {
            server.getDataStorage().saveAndJoin();
        }

        ShipBlueprint.ReplicaPlan replicaPlan =
                ShipBlueprint.prepareReplica(sourceLevel, savedData.sourceAnchor());
        if (!replicaPlan.success()) {
            if (isUnloaded(replicaPlan.failure())) {
                return false;
            }
            abortRecoveredAscent(server, null);
            return false;
        }

        if (!savedData.shipFingerprint().equals(replicaPlan.fingerprint())) {
            abortRecoveredAscent(server, "message.orbiscraft.ship.ascent.recovery_changed");
            return false;
        }

        ShipBlueprint.LaunchPlan launchPlan =
                ShipBlueprint.prepareLaunch(sourceLevel, savedData.sourceAnchor());
        if (!launchPlan.success()) {
            if (isUnloaded(launchPlan.failure())) {
                return false;
            }
            abortRecoveredAscent(server, null);
            return false;
        }

        ShipBlueprint.Failure destinationFailure = savedData.orbitalTransfer()
                ? ShipBlueprint.Failure.NONE
                : ShipBlueprint.validateVerticalMove(
                        sourceLevel,
                        savedData.sourceAnchor(),
                        savedData.ascentHeight()
                );
        if (destinationFailure != ShipBlueprint.Failure.NONE) {
            if (isUnloaded(destinationFailure)) {
                return false;
            }
            String reasonKey = switch (destinationFailure) {
                case TARGET_OCCUPIED -> "message.orbiscraft.ship.ascent.destination_occupied";
                case TARGET_OUT_OF_BOUNDS, ENTITY_OUT_OF_BOUNDS ->
                        "message.orbiscraft.ship.ascent.destination_out_of_bounds";
                default -> "message.orbiscraft.ship.ascent.transfer_failed";
            };
            abortRecoveredAscent(server, reasonKey);
            return false;
        }

        activateAscent(
                server,
                sourceLevel,
                savedData.sourceAnchor(),
                replicaPlan.blocks(),
                replicaPlan.entities(),
                launchPlan.thrusterPositions(),
                sourceLevel.getGameTime() - savedData.elapsedTicks(),
                savedData.durationTicks(),
                savedData.ascentHeight()
        );

        long elapsed = savedData.elapsedTicks();
        int progress = savedData.durationTicks() <= 0 ? 0
                : (int) Math.min(100L, elapsed * 100L / savedData.durationTicks());
        server.getPlayerList().broadcastSystemMessage(
                Component.translatable(
                        "message.orbiscraft.ship.ascent.recovery_resumed",
                        elapsed / 20L,
                        savedData.durationTicks() / 20L,
                        progress
                ),
                false
        );
        return true;
    }

    private static void abortRecoveredAscent(MinecraftServer server, String reasonKey) {
        stop(server);
        if (reasonKey == null) {
            server.getPlayerList().broadcastSystemMessage(
                    Component.translatable("message.orbiscraft.ship.ascent.recovery_aborted"),
                    false
            );
        } else {
            server.getPlayerList().broadcastSystemMessage(
                    Component.translatable(
                            "message.orbiscraft.ship.ascent.recovery_aborted_reason",
                            Component.translatable(reasonKey)
                    ),
                    false
            );
        }
    }

    private static boolean isUnloaded(ShipBlueprint.Failure failure) {
        return failure == ShipBlueprint.Failure.UNLOADED_CHUNK
                || failure == ShipBlueprint.Failure.SOURCE_UNLOADED_CHUNK;
    }

    private static ServerLevel findLevel(MinecraftServer server, String dimension) {
        for (ServerLevel candidate : server.getAllLevels()) {
            if (candidate.dimension().identifier().toString().equals(dimension)) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean sendIfSupported(ServerPlayer player, ShipReplicaPayload payload) {
        if (!ServerPlayNetworking.canSend(player, ShipReplicaPayload.TYPE)) {
            return false;
        }
        ServerPlayNetworking.send(player, payload);
        return true;
    }
}
