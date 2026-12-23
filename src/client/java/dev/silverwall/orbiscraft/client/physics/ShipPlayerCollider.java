package dev.silverwall.orbiscraft.client.physics;

import dev.silverwall.orbiscraft.block.ShipAscentCurve;
import dev.silverwall.orbiscraft.block.ShipCollisionResolver;
import dev.silverwall.orbiscraft.block.ShipCollisionManager;
import dev.silverwall.orbiscraft.network.ShipPlayerMotionPayload;
import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Resolves the moving ship as a continuous collision body after vanilla player
 * physics. Player motion is transformed into the ship's translating frame and
 * swept against every box in the captured block collision shapes.
 *
 * This follows Create's ContraptionCollider approach, specialized to OrbisCraft's
 * vertical-only ascent: use start/end transforms, include the full movement
 * sweep, stop at the first wall/floor/ceiling contact, and allow sliding.
 */
public final class ShipPlayerCollider {
    private static final double COLLISION_EPSILON = 1.0E-4;
    private static final double MIN_MOVEMENT_SQUARED = 1.0E-10;
    private static final double BROAD_PHASE_MARGIN = 0.08;
    private static final int MAX_SLIDE_PASSES = 4;

    private static LocalPlayer tickPlayer;
    private static ClientLevel tickLevel;
    private static ShipReplicaPayload tickPayload;
    private static Vec3 tickStartPosition;
    private static AABB tickStartBounds;
    private static double tickStartLift;

    private ShipPlayerCollider() {
    }

    public static void reset() {
        clearTickSnapshot();
    }

    /**
     * Stores the position before vanilla movement. This is deliberately a
     * read-only start phase; all corrections are applied after player physics.
     */
    public static void beginTick(
            LocalPlayer player,
            ClientLevel level,
            ShipReplicaPayload payload
    ) {
        if (!isValid(player, level, payload)) {
            clearTickSnapshot();
            return;
        }

        tickPlayer = player;
        tickLevel = level;
        tickPayload = payload;
        tickStartPosition = player.position();
        tickStartBounds = player.getBoundingBox();
        tickStartLift = liftAt(payload, level.getGameTime() - payload.ascentStartGameTime());
    }

    /**
     * Resolves the player's whole movement through the ship's local block
     * geometry, including walls, floors and ceilings, then restores world space.
     */
    public static void tick(
            LocalPlayer player,
            ClientLevel level,
            ShipReplicaPayload payload
    ) {
        if (!isValid(player, level, payload)) {
            clearTickSnapshot();
            return;
        }

        if (tickPlayer != player || tickLevel != level || tickPayload != payload
                || tickStartPosition == null || tickStartBounds == null) {
            beginTick(player, level, payload);
            return;
        }

        double currentLift = liftAt(payload, level.getGameTime() - payload.ascentStartGameTime());
        double liftDelta = currentLift - tickStartLift;

        Vec3 vanillaMovement = player.position().subtract(tickStartPosition);
        Vec3 relativeMovement = vanillaMovement.subtract(0.0, liftDelta, 0.0);
        AABB shipLocalPlayerBounds = tickStartBounds.move(0.0, -tickStartLift, 0.0);
        ShipCollisionResolver.Result resolution = ShipCollisionResolver.resolve(
                player,
                level,
                payload,
                shipLocalPlayerBounds,
                relativeMovement,
                player.maxUpStep()
        );

        Vec3 resolvedWorldMovement = resolution.movement().add(0.0, liftDelta, 0.0);
        Vec3 targetPosition = tickStartPosition.add(resolvedWorldMovement);
        Vec3 currentPosition = player.position();
        boolean positionCorrected = targetPosition.distanceToSqr(currentPosition) > 1.0E-9;
        if (positionCorrected) {
            player.setPos(targetPosition.x, targetPosition.y, targetPosition.z);
        }

        Vec3 velocity = player.getDeltaMovement();
        boolean motionCorrected = false;
        if (resolution.hitX() && velocity.x * relativeMovement.x > 0.0) {
            velocity = new Vec3(0.0, velocity.y, velocity.z);
            motionCorrected = true;
        }
        if (resolution.hitZ() && velocity.z * relativeMovement.z > 0.0) {
            velocity = new Vec3(velocity.x, velocity.y, 0.0);
            motionCorrected = true;
        }
        if (resolution.hitY()) {
            if (relativeMovement.y < 0.0 && velocity.y < 0.0) {
                velocity = new Vec3(velocity.x, 0.0, velocity.z);
                motionCorrected = true;
            } else if (relativeMovement.y > 0.0 && velocity.y > 0.0) {
                velocity = new Vec3(velocity.x, 0.0, velocity.z);
                motionCorrected = true;
            }
        }
        if (motionCorrected) {
            player.setDeltaMovement(velocity);
        }

        if (resolution.grounded()) {
            player.setOnGround(true);
            player.fallDistance = 0.0F;
        }

        if ((positionCorrected || resolution.collided())
                && ClientPlayNetworking.canSend(ShipPlayerMotionPayload.TYPE)) {
            ClientPlayNetworking.send(new ShipPlayerMotionPayload(
                    velocity.x,
                    velocity.y,
                    velocity.z,
                    player.onGround()
            ));
        }

        clearTickSnapshot();
    }

    private static boolean isValid(
            LocalPlayer player,
            ClientLevel level,
            ShipReplicaPayload payload
    ) {
        return player != null
                && level != null
                && payload != null
                && payload.active()
                && payload.ascentActive()
                && payload.dimension().equals(level.dimension().identifier().toString())
                && player.isAlive()
                && !player.isSpectator()
                && !player.noPhysics
                && player.getVehicle() == null;
    }

    private static double liftAt(ShipReplicaPayload payload, double elapsedTicks) {
        return payload.ascentHeight()
                * ShipAscentCurve.easedProgress(elapsedTicks, payload.ascentDurationTicks());
    }

    private static void clearTickSnapshot() {
        tickPlayer = null;
        tickLevel = null;
        tickPayload = null;
        tickStartPosition = null;
        tickStartBounds = null;
        tickStartLift = 0.0;
    }

    private record MovementResolution(
            Vec3 movement,
            boolean hitX,
            boolean hitY,
            boolean hitZ,
            boolean grounded
    ) {
    }

    private record SweepHit(double time, int axis) {
    }

    private record AxisTimes(double entry, double exit) {
    }
}
