package dev.silverwall.orbiscraft.block;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.WeakHashMap;

import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Supplies the server and client with the exact per-block collision geometry
 * of the moving ship replica. The real blocks remain at their launch position
 * until the transactional landing completes.
 *
 * Players standing on the moving collision surface are carried by the same
 * vertical delta as the rendered replica. The player is not part of the ship
 * snapshot, so carrying them cannot affect the materialization fingerprint.
 */
public final class ShipCollisionManager {
    private static final Map<MinecraftServer, ServerShip> SERVER_SHIPS = new WeakHashMap<>();
    private static volatile ShipReplicaPayload CLIENT_SHIP;

    private ShipCollisionManager() {
    }

    public static void startServer(
            MinecraftServer server,
            ShipReplicaPayload payload,
            long elapsedTicks
    ) {
        if (payload == null || !payload.active() || !payload.ascentActive()) {
            SERVER_SHIPS.remove(server);
            return;
        }
        double lift = liftAt(payload, elapsedTicks);
        SERVER_SHIPS.put(server, new ServerShip(payload, lift));
    }

    public static void cancelServer(MinecraftServer server) {
        ServerShip active = SERVER_SHIPS.get(server);
        if (active != null) {
            for (ServerLevel level : server.getAllLevels()) {
                if (active.payload().dimension().equals(level.dimension().identifier().toString())) {
                    carrySupportedPlayers(level, active.payload(), active.lift(), -active.lift(), false);
                    break;
                }
            }
        }
        SERVER_SHIPS.remove(server);
    }

    public static void stopServer(MinecraftServer server) {
        SERVER_SHIPS.remove(server);
    }

    public static void setClientPayload(ShipReplicaPayload payload) {
        CLIENT_SHIP = payload != null && payload.active() && payload.ascentActive()
                ? payload
                : null;
    }

    /**
     * Applies the local player's post-collision state to the authoritative server
     * player. The client performs contact resolution; the server only accepts
     * the motion update while the player is actually touching the moving ship.
     */
    public static void applyClientMotion(
            ServerPlayer player,
            ShipPlayerMotionPayload motion
    ) {
        if (player == null || motion == null || !player.isAlive()
                || player.isSpectator() || player.noPhysics || player.getVehicle() != null) {
            return;
        }

        double velocityX = motion.velocityX();
        double velocityY = motion.velocityY();
        double velocityZ = motion.velocityZ();
        if (!Double.isFinite(velocityX) || !Double.isFinite(velocityY) || !Double.isFinite(velocityZ)
                || Math.abs(velocityX) > 10.0 || Math.abs(velocityY) > 10.0 || Math.abs(velocityZ) > 10.0) {
            return;
        }

        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        ServerShip active = SERVER_SHIPS.get(level.getServer());
        if (active == null
                || !active.payload().dimension().equals(level.dimension().identifier().toString())
                || !isNearMovingSurface(level, player, active.payload(), active.lift())) {
            return;
        }

        player.setDeltaMovement(velocityX, velocityY, velocityZ);
        player.setOnGround(motion.onGround());
        if (motion.onGround()) {
            player.fallDistance = 0.0F;
            player.connection.aboveGroundTickCount = 0;
            player.connection.aboveGroundVehicleTickCount = 0;
        }
    }

    private static boolean isNearMovingSurface(
            ServerLevel level,
            ServerPlayer player,
            ShipReplicaPayload payload,
            double lift
    ) {
        AABB playerBox = player.getBoundingBox();
        boolean[] touching = {false};
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            var pos = payload.anchor().offset(block.relativePos());
            double blockX = pos.getX();
            double blockY = pos.getY();
            double blockZ = pos.getZ();
            if (playerBox.maxX <= blockX || playerBox.minX >= blockX + 1.0
                    || playerBox.maxY <= blockY + lift || playerBox.minY >= blockY + lift + 1.0
                    || playerBox.maxZ <= blockZ || playerBox.minZ >= blockZ + 1.0
                    || !level.hasChunkAt(pos)) {
                continue;
            }

            VoxelShape shape = block.state().getCollisionShape(level, pos, CollisionContext.of(player));
            if (shape.isEmpty()) {
                continue;
            }
            shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> {
                if (touching[0]) {
                    return;
                }
                double surfaceMinX = blockX + minX;
                double surfaceMaxX = blockX + maxX;
                double surfaceMinZ = blockZ + minZ;
                double surfaceMaxZ = blockZ + maxZ;
                if (surfaceMaxX <= playerBox.minX || surfaceMinX >= playerBox.maxX
                        || surfaceMaxZ <= playerBox.minZ || surfaceMinZ >= playerBox.maxZ) {
                    return;
                }

                double surfaceTop = blockY + maxY + lift;
                double gap = playerBox.minY - surfaceTop;
                if (gap >= -0.85 && gap <= 0.35 && playerBox.maxY > surfaceTop) {
                    touching[0] = true;
                }
            });
            if (touching[0]) {
                return true;
            }
        }
        return false;
    }

    /**
     * Advances the collision proxy and carries players whose feet were
     * supported by the previous ship surface. Called once per server tick
     * after the persisted ascent clock has advanced.
     */
    public static void updateServer(
            MinecraftServer server,
            ServerLevel level,
            long elapsedTicks
    ) {
        ServerShip active = SERVER_SHIPS.get(server);
        if (active == null
                || !active.payload().dimension().equals(level.dimension().identifier().toString())) {
            return;
        }

        ShipReplicaPayload payload = active.payload();
        double nextLift = liftAt(payload, elapsedTicks);
        // Players are carried by their own client (see the client-side post-physics resolver).
        SERVER_SHIPS.put(server, new ServerShip(payload, nextLift));
    }

    /**
     * Places a player who joins during an ascent onto the matching point of the
     * moving deck. This also handles players whose saved position is from an
     * earlier point in the same ascent.
     */
    public static void synchronizeJoiningPlayer(ServerLevel level, ServerPlayer player) {
        ServerShip active = SERVER_SHIPS.get(level.getServer());
        if (active == null
                || !active.payload().dimension().equals(level.dimension().identifier().toString())
                || active.lift() <= 1.0E-6) {
            return;
        }

        double previousLift = findSupportedLift(level, active.payload(), player, active.lift());
        if (previousLift < 0.0) {
            return;
        }

        double correction = active.lift() - previousLift;
        if (correction > 0.01) {
            movePlayerWithShip(player, correction);
        }
    }

    private static double findSupportedLift(
            ServerLevel level,
            ShipReplicaPayload payload,
            ServerPlayer player,
            double maxLift
    ) {
        AABB playerBox = player.getBoundingBox();
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            var pos = payload.anchor().offset(block.relativePos());
            if (!level.hasChunkAt(pos)) {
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

            AABB localBounds = shape.bounds();
            double candidateLift = playerBox.minY - (pos.getY() + localBounds.maxY);
            if (candidateLift < -0.30 || candidateLift > maxLift + 0.30) {
                continue;
            }
            double clampedLift = Math.max(0.0, Math.min(maxLift, candidateLift));
            AABB surface = localBounds.move(
                    pos.getX(),
                    pos.getY() + clampedLift,
                    pos.getZ()
            );
            if (Math.abs(surface.maxY - playerBox.minY) <= 0.30
                    && surface.maxX > playerBox.minX + 0.015
                    && surface.minX < playerBox.maxX - 0.015
                    && surface.maxZ > playerBox.minZ + 0.015
                    && surface.minZ < playerBox.maxZ - 0.015) {
                return clampedLift;
            }
        }
        return -1.0;
    }

    /**
     * Appends collision shapes to Entity.collectAllColliders. Shapes use each
     * captured BlockState's own collision shape, so slabs, stairs, doors,
     * fences and irregular silhouettes retain their expected geometry.
     */
    public static List<VoxelShape> collectCollisions(
            Entity source,
            Level level,
            AABB queryBox
    ) {
        ActiveGeometry active = activeGeometry(source, level);
        if (active == null || active.lift() <= 1.0E-6 || queryBox == null) {
            return List.of();
        }

        ShipReplicaPayload payload = active.payload();
        double lift = active.lift();
        CollisionContext context = CollisionContext.of(source);
        List<VoxelShape> collisions = new ArrayList<>();
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            var sourcePos = payload.anchor().offset(block.relativePos());
            double blockX = sourcePos.getX();
            double blockY = sourcePos.getY() + lift;
            double blockZ = sourcePos.getZ();
            if (queryBox.maxX <= blockX || queryBox.minX >= blockX + 1.0
                    || queryBox.maxY <= blockY || queryBox.minY >= blockY + 1.0
                    || queryBox.maxZ <= blockZ || queryBox.minZ >= blockZ + 1.0) {
                continue;
            }
            if (!level.hasChunkAt(sourcePos)) {
                continue;
            }

            VoxelShape localShape = block.state().getCollisionShape(level, sourcePos, context);
            if (localShape.isEmpty()) {
                continue;
            }

            VoxelShape movingShape = localShape.move(blockX, blockY, blockZ);
            if (movingShape.bounds().intersects(queryBox)) {
                collisions.add(movingShape);
            }
        }
        return collisions;
    }

    /**
     * Removes the source ship's now-invisible block collisions while the
     * moving collision proxy is active. Other world blocks are untouched.
     */
    public static void filterSourceCollisions(
            Entity source,
            Level level,
            AABB queryBox,
            List<VoxelShape> collisions
    ) {
        ActiveGeometry active = activeGeometry(source, level);
        if (active == null || active.lift() <= 1.0E-6 || queryBox == null || collisions.isEmpty()) {
            return;
        }

        Set<CollisionBoundsKey> sourceBounds = new HashSet<>();
        CollisionContext context = CollisionContext.of(source);
        for (ShipReplicaPayload.BlockEntry block : active.payload().blocks()) {
            var pos = active.payload().anchor().offset(block.relativePos());
            double x = pos.getX();
            double y = pos.getY();
            double z = pos.getZ();
            if (queryBox.maxX <= x || queryBox.minX >= x + 1.0
                    || queryBox.maxY <= y || queryBox.minY >= y + 1.0
                    || queryBox.maxZ <= z || queryBox.minZ >= z + 1.0
                    || !level.hasChunkAt(pos)) {
                continue;
            }

            VoxelShape shape = block.state().getCollisionShape(level, pos, context);
            if (shape.isEmpty()) {
                continue;
            }
            AABB bounds = shape.bounds().move(x, y, z);
            if (bounds.intersects(queryBox)) {
                sourceBounds.add(CollisionBoundsKey.from(bounds));
            }
        }

        if (!sourceBounds.isEmpty()) {
            collisions.removeIf(shape -> sourceBounds.contains(CollisionBoundsKey.from(shape.bounds())));
        }
    }

    private static ActiveGeometry activeGeometry(Entity source, Level level) {
        if (source == null || level == null) {
            return null;
        }
        if (level.isClientSide()) {
            ShipReplicaPayload payload = CLIENT_SHIP;
            if (payload == null
                    || !payload.dimension().equals(level.dimension().identifier().toString())) {
                return null;
            }
            double elapsedTicks = level.getGameTime() - payload.ascentStartGameTime();
            return new ActiveGeometry(payload, liftAt(payload, elapsedTicks));
        }
        if (level instanceof ServerLevel serverLevel) {
            ServerShip active = SERVER_SHIPS.get(serverLevel.getServer());
            if (active == null
                    || !active.payload().dimension().equals(level.dimension().identifier().toString())) {
                return null;
            }
            return new ActiveGeometry(active.payload(), active.lift());
        }
        return null;
    }

    private record ActiveGeometry(ShipReplicaPayload payload, double lift) {
    }

    private record CollisionBoundsKey(
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ
    ) {
        private static CollisionBoundsKey from(AABB bounds) {
            return new CollisionBoundsKey(
                    bounds.minX, bounds.minY, bounds.minZ,
                    bounds.maxX, bounds.maxY, bounds.maxZ
            );
        }
    }

    private static void carrySupportedPlayers(
            ServerLevel level,
            ShipReplicaPayload payload,
            double previousLift,
            double liftDelta,
            boolean includeJumping
    ) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;

        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            var pos = payload.anchor().offset(block.relativePos());
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        if (minX == Integer.MAX_VALUE) {
            return;
        }

        // Include the full ship footprint and enough vertical room for a player
        // standing inside the cabin or jumping from the deck.
        AABB searchBounds = new AABB(
                minX - 0.25,
                minY + previousLift - 0.30,
                minZ - 0.25,
                maxX + 1.25,
                maxY + previousLift + 3.5,
                maxZ + 1.25
        );

        // Use the server's authoritative player list rather than the generic
        // entity-section query. This guarantees that connected players are
        // considered even when their entity section changes during the ascent.
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level || player.getVehicle() != null) {
                continue;
            }

            AABB playerBox = player.getBoundingBox();
            if (!playerBox.intersects(searchBounds)) {
                continue;
            }

            boolean ridingShip = false;
            double maxGapAboveDeck = includeJumping ? 2.5 : 0.30;
            for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
                var pos = payload.anchor().offset(block.relativePos());
                if (!level.hasChunkAt(pos)) {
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

                AABB surface = shape.bounds().move(
                        pos.getX(),
                        pos.getY() + previousLift,
                        pos.getZ()
                );
                double gapAboveSurface = playerBox.minY - surface.maxY;
                if (gapAboveSurface < -0.30 || gapAboveSurface > maxGapAboveDeck) {
                    continue;
                }

                if (surface.maxX > playerBox.minX + 0.015
                        && surface.minX < playerBox.maxX - 0.015
                        && surface.maxZ > playerBox.minZ + 0.015
                        && surface.minZ < playerBox.maxZ - 0.015) {
                    ridingShip = true;
                    break;
                }
            }

            if (ridingShip) {
                movePlayerWithShip(player, liftDelta);
            }
        }
    }

    private static void movePlayerWithShip(ServerPlayer player, double verticalDelta) {
        if (Math.abs(verticalDelta) <= 1.0E-6) {
            return;
        }

        // A raw setPos only changes the server-side entity coordinates. The
        // owning client continues sending movement from its old position, so
        // the server can immediately pull the player back down. ServerPlayer's
        // relative teleport updates the connection's teleport baseline and
        // synchronizes the exact same vertical offset with the controlling client.
        var velocity = player.getDeltaMovement();
        player.teleportRelative(0.0, verticalDelta, 0.0);

        // Keep the player's horizontal input and intentional upward jump intact.
        if (velocity.y < 0.0) {
            velocity = new net.minecraft.world.phys.Vec3(velocity.x, 0.0, velocity.z);
        }
        player.setDeltaMovement(velocity);
    }

    private static double liftAt(ShipReplicaPayload payload, double elapsedTicks) {
        return payload.ascentHeight()
                * ShipAscentCurve.easedProgress(elapsedTicks, payload.ascentDurationTicks());
    }

    private record ServerShip(ShipReplicaPayload payload, double lift) {
    }
}
