package dev.silverwall.orbiscraft.client.physics;

import java.util.ArrayList;
import java.util.List;

import dev.silverwall.orbiscraft.block.ShipAscentCurve;
import dev.silverwall.orbiscraft.block.ShipCollisionManager;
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
        if (currentLift <= 1.0E-6 && tickStartLift <= 1.0E-6) {
            clearTickSnapshot();
            return;
        }

        Vec3 vanillaMovement = player.position().subtract(tickStartPosition);
        Vec3 relativeMovement = vanillaMovement.subtract(0.0, liftDelta, 0.0);
        AABB shipLocalPlayerBounds = tickStartBounds.move(0.0, -tickStartLift, 0.0);
        List<AABB> colliders = collectShipColliders(player, level, payload,
                shipLocalPlayerBounds, relativeMovement);

        if (colliders.isEmpty()) {
            clearTickSnapshot();
            return;
        }

        MovementResolution resolution = resolveWithStep(
                shipLocalPlayerBounds,
                relativeMovement,
                colliders,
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

        if ((positionCorrected || resolution.hitX() || resolution.hitY() || resolution.hitZ())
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

    private static List<AABB> collectShipColliders(
            LocalPlayer player,
            ClientLevel level,
            ShipReplicaPayload payload,
            AABB startBounds,
            Vec3 movement
    ) {
        AABB sweptBounds = startBounds.expandTowards(movement).inflate(BROAD_PHASE_MARGIN);
        CollisionContext context = CollisionContext.of(player);
        List<AABB> colliders = new ArrayList<>();

        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            var pos = payload.anchor().offset(block.relativePos());
            double blockX = pos.getX();
            double blockY = pos.getY();
            double blockZ = pos.getZ();

            AABB cellBounds = new AABB(blockX, blockY, blockZ,
                    blockX + 1.0, blockY + 1.0, blockZ + 1.0).inflate(0.5);
            if (!cellBounds.intersects(sweptBounds) || !level.hasChunkAt(pos)) {
                continue;
            }

            // The source footprint is intentionally collision-free during ascent.
            // Read the captured state through the bypass, like Create reads collision
            // geometry from its contraption-local snapshot, so the moving deck remains solid.
            VoxelShape shape = ShipCollisionManager.getSourceCollisionShape(
                    block.state(), level, pos, context
            );
            if (shape.isEmpty()) {
                continue;
            }

            shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> {
                AABB collisionBox = new AABB(
                        blockX + minX,
                        blockY + minY,
                        blockZ + minZ,
                        blockX + maxX,
                        blockY + maxY,
                        blockZ + maxZ
                );
                if (collisionBox.intersects(sweptBounds)) {
                    colliders.add(collisionBox);
                }
            });
        }

        return colliders;
    }

    private static MovementResolution resolveWithStep(
            AABB startBounds,
            Vec3 requestedMovement,
            List<AABB> colliders,
            float maximumStep
    ) {
        MovementResolution normal = resolveSweep(startBounds, requestedMovement, colliders);
        if ((!normal.hitX() && !normal.hitZ())
                || requestedMovement.y > 1.0E-6
                || maximumStep <= 1.0E-4) {
            return normal;
        }

        MovementResolution climb = resolveSweep(
                startBounds,
                new Vec3(0.0, maximumStep, 0.0),
                colliders
        );
        if (climb.movement().y < maximumStep - COLLISION_EPSILON) {
            return normal;
        }

        AABB raisedBounds = startBounds.move(0.0, climb.movement().y, 0.0);
        MovementResolution horizontal = resolveSweep(
                raisedBounds,
                new Vec3(requestedMovement.x, 0.0, requestedMovement.z),
                colliders
        );
        AABB movedBounds = raisedBounds.move(
                horizontal.movement().x,
                0.0,
                horizontal.movement().z
        );

        double downwardDistance = climb.movement().y + Math.max(0.0, -requestedMovement.y);
        MovementResolution descend = resolveSweep(
                movedBounds,
                new Vec3(0.0, -downwardDistance, 0.0),
                colliders
        );

        Vec3 steppedMovement = new Vec3(
                horizontal.movement().x,
                climb.movement().y + descend.movement().y,
                horizontal.movement().z
        );
        if (steppedMovement.horizontalDistanceSqr()
                <= normal.movement().horizontalDistanceSqr() + 1.0E-8) {
            return normal;
        }

        return new MovementResolution(
                steppedMovement,
                horizontal.hitX(),
                climb.hitY() || descend.hitY(),
                horizontal.hitZ(),
                descend.grounded()
        );
    }

    /**
     * Sweeps the player's AABB through the ship's axis-aligned block boxes.
     * Resolving one contact axis at a time leaves the remaining components free
     * to slide along walls, just like vanilla's collision response.
     */
    private static MovementResolution resolveSweep(
            AABB startBounds,
            Vec3 requestedMovement,
            List<AABB> colliders
    ) {
        AABB movingBounds = startBounds;
        Vec3 remaining = requestedMovement;
        Vec3 allowed = Vec3.ZERO;
        boolean hitX = false;
        boolean hitY = false;
        boolean hitZ = false;
        boolean grounded = false;

        for (int pass = 0; pass < MAX_SLIDE_PASSES; pass++) {
            if (remaining.lengthSqr() <= MIN_MOVEMENT_SQUARED) {
                break;
            }

            SweepHit hit = findEarliestHit(movingBounds, remaining, colliders);
            if (hit == null) {
                allowed = allowed.add(remaining);
                movingBounds = movingBounds.move(remaining.x, remaining.y, remaining.z);
                break;
            }

            double movementLength = Math.max(remaining.length(), 1.0E-9);
            double advanceFraction = Math.max(
                    0.0,
                    Math.min(1.0, hit.time() - COLLISION_EPSILON / movementLength)
            );
            Vec3 advance = remaining.scale(advanceFraction);
            allowed = allowed.add(advance);
            movingBounds = movingBounds.move(advance.x, advance.y, advance.z);

            Vec3 leftover = remaining.scale(1.0 - advanceFraction);
            if (hit.axis() == 0) {
                hitX = true;
                remaining = new Vec3(0.0, leftover.y, leftover.z);
            } else if (hit.axis() == 1) {
                hitY = true;
                if (remaining.y < 0.0) {
                    grounded = true;
                }
                remaining = new Vec3(leftover.x, 0.0, leftover.z);
            } else {
                hitZ = true;
                remaining = new Vec3(leftover.x, leftover.y, 0.0);
            }
        }

        return new MovementResolution(allowed, hitX, hitY, hitZ, grounded);
    }

    private static SweepHit findEarliestHit(
            AABB movingBounds,
            Vec3 movement,
            List<AABB> colliders
    ) {
        SweepHit best = null;
        double bestTime = Double.POSITIVE_INFINITY;

        for (AABB obstacle : colliders) {
            if (movingBounds.intersects(obstacle)) {
                continue;
            }

            AxisTimes xTimes = axisTimes(
                    movingBounds.minX, movingBounds.maxX,
                    obstacle.minX, obstacle.maxX,
                    movement.x
            );
            if (xTimes == null) {
                continue;
            }

            AxisTimes yTimes = axisTimes(
                    movingBounds.minY, movingBounds.maxY,
                    obstacle.minY, obstacle.maxY,
                    movement.y
            );
            if (yTimes == null) {
                continue;
            }

            AxisTimes zTimes = axisTimes(
                    movingBounds.minZ, movingBounds.maxZ,
                    obstacle.minZ, obstacle.maxZ,
                    movement.z
            );
            if (zTimes == null) {
                continue;
            }

            double entryTime = Math.max(xTimes.entry(), Math.max(yTimes.entry(), zTimes.entry()));
            double exitTime = Math.min(xTimes.exit(), Math.min(yTimes.exit(), zTimes.exit()));
            if (entryTime > exitTime || exitTime < 0.0
                    || entryTime < -1.0E-8 || entryTime > 1.0
                    || entryTime >= bestTime) {
                continue;
            }

            int axis;
            if (xTimes.entry() >= yTimes.entry() && xTimes.entry() >= zTimes.entry()) {
                axis = 0;
            } else if (yTimes.entry() >= zTimes.entry()) {
                axis = 1;
            } else {
                axis = 2;
            }

            bestTime = Math.max(0.0, entryTime);
            best = new SweepHit(bestTime, axis);
        }

        return best;
    }

    private static AxisTimes axisTimes(
            double movingMin,
            double movingMax,
            double obstacleMin,
            double obstacleMax,
            double movement
    ) {
        if (Math.abs(movement) <= 1.0E-12) {
            if (movingMax <= obstacleMin || movingMin >= obstacleMax) {
                return null;
            }
            return new AxisTimes(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
        }

        if (movement > 0.0) {
            return new AxisTimes(
                    (obstacleMin - movingMax) / movement,
                    (obstacleMax - movingMin) / movement
            );
        }

        return new AxisTimes(
                (obstacleMax - movingMin) / movement,
                (obstacleMin - movingMax) / movement
        );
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
