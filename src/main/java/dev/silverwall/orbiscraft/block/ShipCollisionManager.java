package dev.silverwall.orbiscraft.block;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.WeakHashMap;

import dev.silverwall.orbiscraft.network.ShipPlayerMotionPayload;
import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Supplies the server and client with the exact per-block collision geometry
 * of the moving ship replica. The real blocks remain at their launch position
 * until the transactional landing completes.
 *
 * The local client resolves contact with the moving deck after vanilla player
 * physics and synchronizes the resulting motion to the server. The player is
 * not part of the ship snapshot or materialization fingerprint.
 */
public final class ShipCollisionManager {
    private static final Map<MinecraftServer, ServerShip> SERVER_SHIPS = new WeakHashMap<>();
    private static volatile ClientShip CLIENT_SHIP;
    private static final ThreadLocal<Integer> SOURCE_SHAPE_BYPASS = ThreadLocal.withInitial(() -> 0);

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
        SERVER_SHIPS.put(server, new ServerShip(payload, lift, sourceBlockPositions(payload)));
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
                ? new ClientShip(payload, sourceBlockPositions(payload))
                : null;
    }

    /**
     * Suppresses collision at the original coordinates of a ship while its
     * moving replica is active. The source states remain intact for landing
     * transactions and crash recovery.
     */
    public static boolean shouldSuppressSourceCollision(BlockGetter blockGetter, BlockPos pos) {
        if (SOURCE_SHAPE_BYPASS.get() > 0 || pos == null || !(blockGetter instanceof Level level)) {
            return false;
        }

        String dimension = level.dimension().identifier().toString();
        if (level.isClientSide()) {
            ClientShip active = CLIENT_SHIP;
            return active != null && active.payload().ascentActive()
                    && active.payload().dimension().equals(dimension)
                    && active.sourceBlockPositions().contains(pos.asLong());
        }
        if (level instanceof ServerLevel serverLevel) {
            ServerShip active = SERVER_SHIPS.get(serverLevel.getServer());
            return active != null && active.payload().ascentActive()
                    && active.payload().dimension().equals(dimension)
                    && active.sourceBlockPositions().contains(pos.asLong());
        }
        return false;
    }

    /**
     * Reads the original block shape for the moving proxy, bypassing the
     * source-position suppression for this internal lookup only.
     */
    public static VoxelShape getSourceCollisionShape(
            BlockState state, Level level, BlockPos pos, CollisionContext context
    ) {
        int depth = SOURCE_SHAPE_BYPASS.get();
        SOURCE_SHAPE_BYPASS.set(depth + 1);
        try {
            return state.getCollisionShape(level, pos, context);
        } finally {
            if (depth == 0) SOURCE_SHAPE_BYPASS.remove();
            else SOURCE_SHAPE_BYPASS.set(depth);
        }
    }

    private static Set<Long> sourceBlockPositions(ShipReplicaPayload payload) {
        Set<Long> positions = new HashSet<>(payload.blocks().size());
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            positions.add(payload.anchor().offset(block.relativePos()).asLong());
        }
        return Set.copyOf(positions);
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
                || !isNearMovingCollision(level, player, active.payload(), active.lift())) {
            return;
        }

        player.setDeltaMovement(velocityX, velocityY, velocityZ);
        player.setOnGround(motion.onGround());
        if (motion.onGround()) {
            player.fallDistance = 0.0F;
        }
    }

    private static boolean isNearMovingCollision(
            ServerLevel level,
            ServerPlayer player,
            ShipReplicaPayload payload,
            double lift
    ) {
        AABB playerBox = player.getBoundingBox();
        AABB proximityBox = playerBox.inflate(0.22);
        boolean[] touching = {false};
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            var pos = payload.anchor().offset(block.relativePos());
            double blockX = pos.getX();
            double blockY = pos.getY();
            double blockZ = pos.getZ();
            if (proximityBox.maxX <= blockX || proximityBox.minX >= blockX + 1.0
                    || proximityBox.maxY <= blockY + lift || proximityBox.minY >= blockY + lift + 1.0
                    || proximityBox.maxZ <= blockZ || proximityBox.minZ >= blockZ + 1.0
                    || !level.hasChunkAt(pos)) {
                continue;
            }

            VoxelShape shape = getSourceCollisionShape(block.state(), level, pos, CollisionContext.of(player));
            if (shape.isEmpty()) {
                continue;
            }
            shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> {
                if (touching[0]) {
                    return;
                }
                AABB movingBox = new AABB(
                        blockX + minX,
                        blockY + minY + lift,
                        blockZ + minZ,
                        blockX + maxX,
                        blockY + maxY + lift,
                        blockZ + maxZ
                );
                touching[0] = movingBox.intersects(proximityBox);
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
        SERVER_SHIPS.put(server, new ServerShip(payload, nextLift, active.sourceBlockPositions()));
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
            VoxelShape shape = getSourceCollisionShape(block.state(), 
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
        if (active == null || queryBox == null) {
            return List.of();
        }

        ShipReplicaPayload payload = active.payload();
        double lift = active.lift();
        AABB searchBox = movementQueryBox(source, queryBox);
        CollisionContext context = CollisionContext.of(source);
        List<VoxelShape> collisions = new ArrayList<>();
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            var sourcePos = payload.anchor().offset(block.relativePos());
            double blockX = sourcePos.getX();
            double blockY = sourcePos.getY() + lift;
            double blockZ = sourcePos.getZ();
            if (searchBox.maxX <= blockX || searchBox.minX >= blockX + 1.0
                    || searchBox.maxY <= blockY || searchBox.minY >= blockY + 1.0
                    || searchBox.maxZ <= blockZ || searchBox.minZ >= blockZ + 1.0) {
                continue;
            }
            if (!level.hasChunkAt(sourcePos)) {
                continue;
            }

            VoxelShape localShape = getSourceCollisionShape(block.state(), level, sourcePos, context);
            if (localShape.isEmpty()) {
                continue;
            }

            VoxelShape movingShape = localShape.move(blockX, blockY, blockZ);
            if (movingShape.bounds().intersects(searchBox)) {
                collisions.add(movingShape);
            }
        }
        return collisions;
    }

    /**
     * Vanilla may ask for colliders using only the current entity box. Include
     * the entity's attempted movement and a small contact margin so moving
     * walls are already present in the list when the player reaches them.
     */
    private static AABB movementQueryBox(Entity source, AABB queryBox) {
        if (source == null) {
            return queryBox.inflate(0.25);
        }
        return queryBox.expandTowards(source.getDeltaMovement()).inflate(0.25);
    }

    private static ActiveGeometry activeGeometry(Entity source, Level level) {
        if (source == null || level == null) {
            return null;
        }
        if (level.isClientSide()) {
            ClientShip clientShip = CLIENT_SHIP;
            if (clientShip == null
                    || !clientShip.payload().dimension().equals(level.dimension().identifier().toString())) {
                return null;
            }
            ShipReplicaPayload payload = clientShip.payload();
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

                VoxelShape shape = getSourceCollisionShape(block.state(), 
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

    private record ServerShip(
            ShipReplicaPayload payload, double lift, Set<Long> sourceBlockPositions
    ) {
    }

    private record ClientShip(ShipReplicaPayload payload, Set<Long> sourceBlockPositions) {
    }
}
