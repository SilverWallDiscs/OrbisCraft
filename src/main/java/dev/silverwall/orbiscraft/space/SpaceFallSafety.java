package dev.silverwall.orbiscraft.space;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.silverwall.orbiscraft.network.ShipTravelPayload;
import dev.silverwall.orbiscraft.network.SpaceFallSnapshotAckPayload;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Returns players who fall out of Space to the Overworld safety height.
 * The final Space frame is captured client-side before the server changes their
 * dimension, using an acknowledgement window rather than racing respawn.
 */
public final class SpaceFallSafety {
    private static final double RESCUE_THRESHOLD_Y = -48.0D;
    private static final double OVERWORLD_RETURN_Y = 2200.0D;
    private static final int SNAPSHOT_ACK_TIMEOUT_TICKS = 40;
    private static final Map<UUID, PendingRescue> PENDING_RESCUES = new HashMap<>();

    private SpaceFallSafety() {
    }

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(
                SpaceFallSnapshotAckPayload.TYPE,
                (payload, context) -> acknowledgeSnapshot(context.player())
        );

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Set<UUID> onlinePlayers = new HashSet<>();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                UUID playerId = player.getUUID();
                onlinePlayers.add(playerId);
                PendingRescue pending = PENDING_RESCUES.get(playerId);

                if (pending != null) {
                    if (!player.isAlive()
                            || !player.level().dimension().equals(ModDimensions.SPACE)) {
                        PENDING_RESCUES.remove(playerId);
                        sendTravelReset(player);
                    } else if (pending.snapshotReady() || pending.ticksRemaining() <= 0) {
                        PENDING_RESCUES.remove(playerId);
                        rescue(server, player);
                    } else {
                        PENDING_RESCUES.put(
                                playerId,
                                new PendingRescue(pending.ticksRemaining() - 1, false)
                        );
                    }
                    continue;
                }

                if (!player.isAlive()
                        || !player.level().dimension().equals(ModDimensions.SPACE)
                        || player.getY() > RESCUE_THRESHOLD_Y) {
                    continue;
                }

                // A client without the OrbisCraft travel channel cannot capture
                // the image, so preserve the original immediate-rescue fallback.
                if (!ServerPlayNetworking.canSend(player, ShipTravelPayload.TYPE)) {
                    rescue(server, player);
                    continue;
                }

                PENDING_RESCUES.put(
                        playerId,
                        new PendingRescue(SNAPSHOT_ACK_TIMEOUT_TICKS, false)
                );
                ServerPlayNetworking.send(player, new ShipTravelPayload(
                        true,
                        ModDimensions.SPACE.identifier().toString(),
                        Level.OVERWORLD.identifier().toString(),
                        0L,
                        1L,
                        "MATERIALIZING"
                ));
            }

            PENDING_RESCUES.keySet().removeIf(playerId -> !onlinePlayers.contains(playerId));
        });
    }

    private static void acknowledgeSnapshot(ServerPlayer player) {
        PendingRescue pending = PENDING_RESCUES.get(player.getUUID());
        if (pending != null) {
            PENDING_RESCUES.put(
                    player.getUUID(),
                    new PendingRescue(pending.ticksRemaining(), true)
            );
        }
    }

    private static void rescue(MinecraftServer server, ServerPlayer player) {
        if (!player.isAlive() || !player.level().dimension().equals(ModDimensions.SPACE)) {
            sendTravelReset(player);
            return;
        }

        double x = player.getX();
        double z = player.getZ();
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        player.stopRiding();
        TeleportTransition transition = new TeleportTransition(
                server.overworld(),
                new Vec3(x, OVERWORLD_RETURN_Y, z),
                Vec3.ZERO,
                yaw,
                pitch,
                TeleportTransition.DO_NOTHING
        );
        ServerPlayer rescued = player.teleport(transition);
        if (rescued != null) {
            rescued.setDeltaMovement(Vec3.ZERO);
            rescued.fallDistance = 0.0F;
            rescued.setOnGround(false);
            rescued.sendSystemMessage(Component.translatable(
                    "message.orbiscraft.space.fall_rescued"
            ));
            if (ServerPlayNetworking.canSend(rescued, ShipTravelPayload.TYPE)) {
                ServerPlayNetworking.send(rescued, new ShipTravelPayload(
                        false,
                        ModDimensions.SPACE.identifier().toString(),
                        Level.OVERWORLD.identifier().toString(),
                        1L,
                        1L,
                        "ARRIVAL"
                ));
            }
        } else {
            sendTravelReset(player);
        }
    }

    private static void sendTravelReset(ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, ShipTravelPayload.TYPE)) {
            ServerPlayNetworking.send(player, new ShipTravelPayload(
                    false, "", "", 0L, 0L, "IDLE"
            ));
        }
    }

    private record PendingRescue(int ticksRemaining, boolean snapshotReady) {
    }
}
