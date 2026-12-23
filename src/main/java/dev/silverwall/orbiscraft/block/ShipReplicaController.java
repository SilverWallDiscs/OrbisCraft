package dev.silverwall.orbiscraft.block;

import java.util.List;
import java.util.Map;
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
 * Controls the temporary visual-only ship replica and its synchronized ascent.
 * No source-world blocks, inventories, or entities are moved in this phase.
 */
public final class ShipReplicaController {
    private static final Map<MinecraftServer, ShipReplicaPayload> ACTIVE = new WeakHashMap<>();
    private static final Map<MinecraftServer, List<BlockPos>> ASCENT_THRUSTERS = new WeakHashMap<>();

    private ShipReplicaController() {
    }

    public static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ShipReplicaPayload payload = ACTIVE.get(server);
            if (payload != null) {
                sendIfSupported(handler.getPlayer(), payload);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(ShipReplicaController::tickAscent);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            ACTIVE.remove(server);
            ASCENT_THRUSTERS.remove(server);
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
        ACTIVE.put(server, payload);
        ASCENT_THRUSTERS.remove(server);
        return broadcast(server, payload);
    }

    /**
     * Starts one server-clocked visual ascent. All clients use the same source
     * world game time, duration, and height, so the grouped replica stays in sync.
     */
    public static int startAscent(
            ServerLevel sourceLevel,
            BlockPos sourceAnchor,
            List<ShipBlueprint.ReplicaBlock> capturedBlocks,
            List<UUID> capturedEntities,
            List<BlockPos> thrusters,
            int durationTicks,
            int ascentHeight
    ) {
        MinecraftServer server = sourceLevel.getServer();
        if (ACTIVE.containsKey(server) || capturedBlocks.isEmpty() || thrusters.isEmpty()
                || durationTicks < 20 || ascentHeight <= 0) {
            return -1;
        }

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
                sourceLevel.getGameTime(),
                durationTicks,
                ascentHeight
        );

        ACTIVE.put(server, payload);
        ASCENT_THRUSTERS.put(server, thrusters.stream().map(BlockPos::immutable).toList());
        return broadcast(server, payload);
    }

    public static boolean stop(MinecraftServer server) {
        ShipReplicaPayload previous = ACTIVE.remove(server);
        ASCENT_THRUSTERS.remove(server);
        if (previous == null) {
            return false;
        }

        ShipReplicaPayload stopped = new ShipReplicaPayload(
                false,
                previous.dimension(),
                previous.anchor(),
                List.of(),
                List.of(),
                false,
                0L,
                0,
                0.0
        );
        broadcast(server, stopped);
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
        ShipReplicaPayload payload = ACTIVE.get(server);
        List<BlockPos> thrusters = ASCENT_THRUSTERS.get(server);
        if (payload == null || !payload.ascentActive() || thrusters == null) {
            return;
        }

        ServerLevel sourceLevel = null;
        for (ServerLevel candidate : server.getAllLevels()) {
            if (candidate.dimension().identifier().toString().equals(payload.dimension())) {
                sourceLevel = candidate;
                break;
            }
        }
        if (sourceLevel == null) {
            return;
        }

        long elapsedTicks = sourceLevel.getGameTime() - payload.ascentStartGameTime();
        if (elapsedTicks < 0L) {
            return;
        }

        if (elapsedTicks >= payload.ascentDurationTicks()) {
            ShipBlueprint.CopyResult moved = ShipBlueprint.moveVertically(
                    sourceLevel,
                    payload.anchor(),
                    (int) Math.round(payload.ascentHeight())
            );
            stop(server);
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

    private static boolean sendIfSupported(ServerPlayer player, ShipReplicaPayload payload) {
        if (!ServerPlayNetworking.canSend(player, ShipReplicaPayload.TYPE)) {
            return false;
        }
        ServerPlayNetworking.send(player, payload);
        return true;
    }
}
