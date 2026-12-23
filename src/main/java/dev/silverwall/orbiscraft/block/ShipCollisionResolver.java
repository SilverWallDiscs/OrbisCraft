package dev.silverwall.orbiscraft.block;

import java.util.ArrayList;
import java.util.List;

import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Shared Create-style swept collision resolver for the translating ship.
 *
 * All captured block shapes are evaluated in the ship's source-local frame.
 * The caller subtracts the ship's previous lift from the entity bounds and
 * the per-tick lift delta from its movement before resolving the sweep.
 */
public final class ShipCollisionResolver {
    private static final double COLLISION_EPSILON = 1.0E-4;
    private static final double MIN_MOVEMENT_SQUARED = 1.0E-10;
    private static final double BROAD_PHASE_MARGIN = 0.08;
    private static final double SUPPORT_TOLERANCE = 0.08;
    private static final int MAX_SLIDE_PASSES = 4;
    private static final int MAX_PENETRATION_PASSES = 8;

    private ShipCollisionResolver() {
    }

    public static Result resolve(
            Entity entity,
            Level level,
            ShipReplicaPayload payload,
            AABB startBounds,
            Vec3 requestedMovement,
            float maximumStep
    ) {
        if (entity == null || level == null || payload == null
                || startBounds == null || requestedMovement == null) {
            return new Result(
                    requestedMovement == null ? Vec3.ZERO : requestedMovement,
                    false, false, false, false, false
            );
        }

        List<AABB> colliders = collectShipColliders(
                entity, level, payload, startBounds, requestedMovement
        );
        if (colliders.isEmpty()) {
            return new Result(requestedMovement, false, false, false, false, false);
        }

        Vec3 penetrationCorrection = depenetrate(startBounds, colliders);
        AABB separatedBounds = startBounds.move(
                penetrationCorrection.x,
                penetrationCorrection.y,
                penetrationCorrection.z
        );

        MovementResolution sweep = resolveWithStep(
                separatedBounds,
                requestedMovement,
                colliders,
                maximumStep
        );
        Vec3 totalMovement = penetrationCorrection.add(sweep.movement());
        AABB finalBounds = separatedBounds.move(
                sweep.movement().x,
                sweep.movement().y,
                sweep.movement().z
        );

        boolean supported = hasSupport(finalBounds, colliders);
        boolean grounded = sweep.grounded() || supported;
        boolean collided = penetrationCorrection.lengthSqr() > MIN_MOVEMENT_SQUARED
                || sweep.hitX() || sweep.hitY() || sweep.hitZ() || supported;

        return new Result(
                totalMovement,
                sweep.hitX(),
                sweep.hitY(),
                sweep.hitZ(),
                grounded,
                collided
        );
    }

    private static List<AABB> collectShipColliders(
            Entity entity,
            Level level,
            ShipReplicaPayload payload,
            AABB startBounds,
            Vec3 movement
    ) {
        AABB sweptBounds = startBounds.expandTowards(movement).inflate(BROAD_PHASE_MARGIN);
        CollisionContext context = CollisionContext.of(entity);
        List<AABB> colliders = new ArrayList<>();

        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            BlockPos pos = payload.anchor().offset(block.relativePos());
            double blockX = pos.getX();
            double blockY = pos.getY();
            double blockZ = pos.getZ();

            AABB cellBounds = new AABB(
                    blockX, blockY, blockZ,
                    blockX + 1.0, blockY + 1.0, blockZ + 1.0
            ).inflate(0.5);
            if (!cellBounds.intersects(sweptBounds) || !level.hasChunkAt(pos)) {
                continue;
            }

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
                if (collisionBox.intersects(sweptBounds)
                        || collisionBox.intersects(startBounds)) {
                    colliders.add(collisionBox);
                }
            });
        }

        return colliders;
    }

    /**
     * Create's continuous collider resolves penetrations as well as future
     * contacts. The earlier OrbisCraft sweep discarded overlapping boxes,
     * which allowed an entity that had already sunk into the deck to fall away.
     */
    private static Vec3 depenetrate(AABB startBounds, List<AABB> colliders) {
        AABB movingBounds = startBounds;
        Vec3 total = Vec3.ZERO;

        for (int pass = 0; pass < MAX_PENETRATION_PASSES; pass++) {
            Vec3 bestPush = null;
            double bestDistance = Double.POSITIVE_INFINITY;

            for (AABB obstacle : colliders) {
                if (!movingBounds.intersects(obstacle)) {
                    continue;
                }

                // A deck that rose into the feet always pushes upward.
                double rise = obstacle.maxY - movingBounds.minY;
                if (rise > 0.0 && rise <= 0.75) {
                    bestPush = new Vec3(0.0, rise, 0.0);
                    break;
                }

                double[] candidates = {
                        obstacle.minX - movingBounds.maxX,
                        obstacle.maxX - movingBounds.minX,
                        obstacle.minY - movingBounds.maxY,
                        obstacle.maxY - movingBounds.minY,
                        obstacle.minZ - movingBounds.maxZ,
                        obstacle.maxZ - movingBounds.minZ
                };
                for (int i = 0; i < candidates.length; i++) {
                    double distance = Math.abs(candidates[i]);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        bestPush = switch (i) {
                            case 0, 1 -> new Vec3(candidates[i], 0.0, 0.0);
                            case 2, 3 -> new Vec3(0.0, candidates[i], 0.0);
                            default -> new Vec3(0.0, 0.0, candidates[i]);
                        };
                    }
                }
            }

            if (bestPush == null) {
                break;
            }
            movingBounds = movingBounds.move(bestPush.x, bestPush.y, bestPush.z);
            total = total.add(bestPush);
        }

        return total;
    }

    private static boolean hasSupport(AABB bounds, List<AABB> colliders) {
        for (AABB obstacle : colliders) {
            double gap = bounds.minY - obstacle.maxY;
            if (gap < -COLLISION_EPSILON || gap > SUPPORT_TOLERANCE) {
                continue;
            }
            if (obstacle.maxX > bounds.minX + 0.015
                    && obstacle.minX < bounds.maxX - 0.015
                    && obstacle.maxZ > bounds.minZ + 0.015
                    && obstacle.minZ < bounds.maxZ - 0.015) {
                return true;
            }
        }
        return false;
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

    public record Result(
            Vec3 movement,
            boolean hitX,
            boolean hitY,
            boolean hitZ,
            boolean grounded,
            boolean collided
    ) {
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
