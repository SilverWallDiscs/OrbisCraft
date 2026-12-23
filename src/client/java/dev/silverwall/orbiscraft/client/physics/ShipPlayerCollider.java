package dev.silverwall.orbiscraft.client.physics;

import dev.silverwall.orbiscraft.block.ShipAscentCurve;
import dev.silverwall.orbiscraft.network.ShipPlayerMotionPayload;
import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Resolves vertical contact with the moving ship after vanilla player physics.
 *
 * Instead of moving the player at START_CLIENT_TICK, this uses each collision
 * shape's individual boxes to find when the rising deck actually reaches the
 * player's feet. It carries a supported player by the exact penetration needed
 * to remain on the surface, while a jump that has cleared the swept surface is
 * left untouched.
 */
public final class ShipPlayerCollider {
    private static final double BELOW_SURFACE_TOLERANCE = 0.35;
    private static final double CONTACT_EPSILON = 0.035;
    private static final double MIN_CORRECTION = 1.0E-6;

    private static ShipReplicaPayload previousPayload;
    private static long previousGameTime = Long.MIN_VALUE;
    private static double previousLift;

    private ShipPlayerCollider() {
    }

    public static void reset() {
        previousPayload = null;
        previousGameTime = Long.MIN_VALUE;
        previousLift = 0.0;
    }

    public static void tick(
            LocalPlayer player,
            ClientLevel level,
            ShipReplicaPayload payload
    ) {
        if (payload == null || !payload.active() || !payload.ascentActive()
                || !payload.dimension().equals(level.dimension().identifier().toString())) {
            reset();
            return;
        }

        long gameTime = level.getGameTime();
        double currentLift = liftAt(payload, gameTime - payload.ascentStartGameTime());
        if (payload != previousPayload || previousGameTime == Long.MIN_VALUE) {
            previousPayload = payload;
            previousGameTime = gameTime;
            previousLift = currentLift;
            return;
        }

        if (gameTime <= previousGameTime) {
            if (gameTime < previousGameTime) {
                previousGameTime = gameTime;
                previousLift = currentLift;
            }
            return;
        }

        double oldLift = previousLift;
        double liftDelta = currentLift - oldLift;
        previousGameTime = gameTime;
        previousLift = currentLift;

        if (liftDelta <= MIN_CORRECTION
                || !player.isAlive()
                || player.isSpectator()
                || player.noPhysics
                || player.getVehicle() != null) {
            return;
        }

        double correction = findUpwardCorrection(player, level, payload, oldLift, liftDelta);
        if (correction <= MIN_CORRECTION) {
            return;
        }

        player.setPos(player.getX(), player.getY() + correction, player.getZ());

        // Match Create's surface-collision response: preserve horizontal input
        // and deliberate upward jumps, but cancel downward velocity on contact.
        Vec3 velocity = player.getDeltaMovement();
        if (velocity.y < 0.0) {
            velocity = new Vec3(velocity.x, 0.0, velocity.z);
        }
        player.setDeltaMovement(velocity);
        player.setOnGround(true);
        player.fallDistance = 0.0F;

        if (ClientPlayNetworking.canSend(ShipPlayerMotionPayload.TYPE)) {
            ClientPlayNetworking.send(new ShipPlayerMotionPayload(
                    velocity.x,
                    velocity.y,
                    velocity.z,
                    true
            ));
        }
    }

    private static double findUpwardCorrection(
            LocalPlayer player,
            ClientLevel level,
            ShipReplicaPayload payload,
            double oldLift,
            double liftDelta
    ) {
        AABB playerBox = player.getBoundingBox();
        double[] bestCorrection = {0.0};

        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            var pos = payload.anchor().offset(block.relativePos());
            double blockX = pos.getX();
            double blockY = pos.getY();
            double blockZ = pos.getZ();

            // Cheap broad-phase rejection before asking the state for its shape.
            if (playerBox.maxX <= blockX || playerBox.minX >= blockX + 1.0
                    || playerBox.maxZ <= blockZ || playerBox.minZ >= blockZ + 1.0
                    || !level.hasChunkAt(pos)) {
                continue;
            }

            VoxelShape shape = block.state().getCollisionShape(
                    level,
                    pos,
                    CollisionContext.of(player)
            );
            if (shape.isEmpty()) {
                continue;
            }

            shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> {
                double surfaceMinX = blockX + minX;
                double surfaceMaxX = blockX + maxX;
                double surfaceMinZ = blockZ + minZ;
                double surfaceMaxZ = blockZ + maxZ;
                if (surfaceMaxX <= playerBox.minX || surfaceMinX >= playerBox.maxX
                        || surfaceMaxZ <= playerBox.minZ || surfaceMinZ >= playerBox.maxZ) {
                    return;
                }

                double previousTop = blockY + maxY + oldLift;
                double currentTop = previousTop + liftDelta;
                double gapFromPreviousSurface = playerBox.minY - previousTop;

                // Only resolve a surface that was touching the player or swept
                // into the player's feet during this exact ascent interval.
                if (gapFromPreviousSurface < -BELOW_SURFACE_TOLERANCE
                        || gapFromPreviousSurface > liftDelta + CONTACT_EPSILON
                        || playerBox.maxY <= previousTop) {
                    return;
                }

                double correction = currentTop - playerBox.minY;
                if (correction > bestCorrection[0]) {
                    bestCorrection[0] = correction;
                }
            });
        }

        return bestCorrection[0];
    }

    private static double liftAt(ShipReplicaPayload payload, double elapsedTicks) {
        return payload.ascentHeight()
                * ShipAscentCurve.easedProgress(elapsedTicks, payload.ascentDurationTicks());
    }
}
