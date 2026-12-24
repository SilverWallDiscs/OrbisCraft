package dev.silverwall.orbiscraft.client.render;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import dev.silverwall.orbiscraft.block.ShipCollisionManager;
import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Lifts the ship's vehicles, mobs and chairs on the client with the same clock
 * as the deck. Boats and horses are simulated by their rider's client, so the
 * server alone cannot carry them.
 */
final class ShipEntityCarrier {
    /** Height of each entity relative to the lifted ship. */
    private static final Map<UUID, Double> LOCAL_Y = new HashMap<>();
    private static double previousLift = Double.NaN;

    private ShipEntityCarrier() {
    }

    static void reset() {
        LOCAL_Y.clear();
        previousLift = Double.NaN;
    }

    static void tick(LocalPlayer player, ClientLevel level, ShipReplicaPayload payload) {
        if (payload == null || !payload.ascentActive()
                || !payload.dimension().equals(level.dimension().identifier().toString())) {
            return;
        }

        double lift = ShipCollisionManager.clientLift(level, payload);
        double delta = Double.isNaN(previousLift) ? 0.0 : lift - previousLift;
        previousLift = lift;

        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof Player || entity instanceof BlockAttachedEntity
                    || entity.getVehicle() != null) {
                continue;
            }
            boolean riddenByMe = entity == player.getRootVehicle();
            // Chairs spawned mid-flight are Interaction entities outside the captured list.
            if (!riddenByMe && !payload.entities().contains(entity.getUUID())
                    && entity.getType() != EntityTypes.INTERACTION) {
                continue;
            }
            if (!ShipCollisionManager.isOverShip(payload, entity)) {
                LOCAL_Y.remove(entity.getUUID());
                continue;
            }

            if (riddenByMe && entity.getControllingPassenger() == player) {
                // I steer it: keep my own movement and just add the ship's.
                entity.setPos(entity.getX(), entity.getY() + delta, entity.getZ());
                LOCAL_Y.put(entity.getUUID(), entity.getY() - lift);
            } else {
                double localY = LOCAL_Y.computeIfAbsent(entity.getUUID(), id -> entity.getY() - lift);
                entity.setPos(entity.getX(), localY + lift, entity.getZ());
            }
            for (Entity passenger : entity.getPassengers()) {
                entity.positionRider(passenger);
            }
        }
    }
}
