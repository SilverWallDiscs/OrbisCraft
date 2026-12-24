package dev.silverwall.orbiscraft.block;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import dev.silverwall.orbiscraft.mixin.EntityMotionSyncInvoker;
import dev.silverwall.orbiscraft.network.ShipPlayerMotionPayload;
import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import dev.silverwall.orbiscraft.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Owns the collision body of the translating ship.
 *
 * This follows Create's split collision flow: each client resolves its own
 * player after vanilla movement, while the server resolves nearby non-player
 * entities and carries captured entity trees as contraption passengers.
 * Captured source blocks stay unchanged until transactional materialization.
 */
public final class ShipCollisionManager {
    private static final Map<MinecraftServer, ServerShip> SERVER_SHIPS = new WeakHashMap<>();
    private static volatile ClientShip CLIENT_SHIP;
    private static volatile double clientLift = Double.NaN;
    private static volatile double clientPreviousLift = Double.NaN;
    private static final ThreadLocal<Integer> SOURCE_SHAPE_BYPASS = ThreadLocal.withInitial(() -> 0);
    private static final double MIN_LIFT_DELTA = 1.0E-6;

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
        ServerLevel level = findLevel(server, payload.dimension());
        ShipAscentSavedData savedData = ShipAscentSavedData.get(server);
        boolean entitiesAtSource = savedData.trackedEntitiesAtSource();

        // A clean shutdown returns only player-mounted trees to their source
        // positions and leaves a persistent tag on those trees. Re-apply the
        // current lift when the ascent resumes after that shutdown.
        if (level != null && lift > MIN_LIFT_DELTA && entitiesAtSource
                && moveCapturedEntitiesByOffset(level, payload.entities(), lift)) {
            entitiesAtSource = false;
            savedData.setTrackedEntitiesAtSource(false);
        }
        SERVER_SHIPS.put(server, new ServerShip(
                payload,
                lift,
                sourceBlockPositions(payload),
                entitiesAtSource
        ));
    }

    public static void cancelServer(MinecraftServer server) {
        ServerShip active = SERVER_SHIPS.get(server);
        if (active != null) {
            ServerLevel level = findLevel(server, active.payload().dimension());
            if (level != null) {
                if (!active.trackedEntitiesAtSource()) {
                    moveCapturedEntitiesByOffset(
                            level,
                            active.payload().entities(),
                            -active.lift()
                    );
                }
                carrySupportedPlayers(
                        level,
                        active.payload(),
                        active.lift(),
                        -active.lift(),
                        false
                );
            }
            ShipAscentSavedData.get(server).setTrackedEntitiesAtSource(true);
        }
        SERVER_SHIPS.remove(server);
    }

    public static void stopServer(MinecraftServer server) {
        SERVER_SHIPS.remove(server);
    }

    /**
     * Freezes captured entities that nobody is riding so they cannot fall through
     * the deck. The client never freezes them, so they stay clickable and in place.
     */
    public static boolean isFrozen(Entity entity) {
        if (entity instanceof Player || !(entity.level() instanceof ServerLevel level)) {
            return false;
        }
        ServerShip active = SERVER_SHIPS.get(level.getServer());
        if (active == null) {
            return false;
        }
        ShipReplicaPayload payload = active.payload();
        return payload.ascentActive()
                && payload.dimension().equals(level.dimension().identifier().toString())
                && payload.entities().contains(entity.getUUID())
                && entity.getSelfAndPassengers().noneMatch(Player.class::isInstance)
                && isOverShip(payload, entity);
    }

    /** False once a vehicle has been ridden off the ship's footprint. */
    public static boolean isOverShip(ShipReplicaPayload payload, Entity entity) {
        double x = entity.getX() - payload.anchor().getX();
        double z = entity.getZ() - payload.anchor().getZ();
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            BlockPos pos = block.relativePos();
            if (x >= pos.getX() - 0.5 && x <= pos.getX() + 1.5
                    && z >= pos.getZ() - 0.5 && z <= pos.getZ() + 1.5) {
                return true;
            }
        }
        return false;
    }

    /** Call once at the end of every client tick, before resolving the player. */
    public static void advanceClientClock(Level level) {
        ClientShip active = CLIENT_SHIP;
        if (active == null) {
            return;
        }
        double now = liftAt(active.payload(),
                level.getGameTime() - active.payload().ascentStartGameTime());
        clientPreviousLift = Double.isNaN(clientLift) ? now : clientLift;
        clientLift = now;
    }

    /** Lift used by client collision and by the player carried this tick. */
    public static double clientLift(Level level, ShipReplicaPayload payload) {
        return Double.isNaN(clientLift)
                ? liftAt(payload, level.getGameTime() - payload.ascentStartGameTime())
                : clientLift;
    }

    public static double renderLift(float partialTick) {
        if (Double.isNaN(clientLift)) {
            return 0.0;
        }
        return clientPreviousLift + (clientLift - clientPreviousLift) * partialTick;
    }

    public static void setClientPayload(ShipReplicaPayload payload) {
        clientLift = Double.NaN;
        clientPreviousLift = Double.NaN;
        CLIENT_SHIP = payload != null && payload.active() && payload.ascentActive()
                ? new ClientShip(payload, sourceBlockPositions(payload))
                : null;
    }

    /**
     * If a process crashed during ascent, move the captured entity trees back
     * to their source pose before the blueprint fingerprint is rebuilt. The
     * saved marker prevents subtracting the lift twice after a clean shutdown.
     */
    public static boolean restorePersistedTrackedEntitiesToSource(
            ServerLevel level,
            ShipAscentSavedData savedData
    ) {
        if (level == null || savedData == null || savedData.trackedEntitiesAtSource()) {
            return false;
        }

        double lift = savedData.ascentHeight()
                * ShipAscentCurve.easedProgress(
                        savedData.elapsedTicks(),
                        savedData.durationTicks()
                );
        moveCapturedEntitiesByOffset(level, savedData.sourceEntityIds(), -lift);
        savedData.setTrackedEntitiesAtSource(true);
        return true;
    }

    /**
     * Returns captured entities to the original positions before the existing
     * transactional copier snapshots and clones them at the destination.
     */
    public static void prepareEntitiesForLanding(MinecraftServer server) {
        ServerShip active = SERVER_SHIPS.get(server);
        if (active == null || active.trackedEntitiesAtSource()) {
            return;
        }

        ServerLevel level = findLevel(server, active.payload().dimension());
        if (level != null) {
            moveCapturedEntitiesByOffset(
                    level, active.payload().entities(), -active.lift()
            );
        }

        SERVER_SHIPS.put(server, new ServerShip(
                active.payload(),
                active.lift(),
                active.sourceBlockPositions(),
                true
        ));
        ShipAscentSavedData.get(server).setTrackedEntitiesAtSource(true);
        server.getDataStorage().saveAndJoin();
    }

    /**
     * Normal shutdown writes the moving player tree back at the source but
     * retains its marker so startServer can put it back on the resumed replica.
     */
    public static void prepareForServerShutdown(MinecraftServer server) {
        ServerShip active = SERVER_SHIPS.get(server);
        if (active == null || active.trackedEntitiesAtSource()) {
            return;
        }

        ServerLevel level = findLevel(server, active.payload().dimension());
        if (level != null) {
            moveCapturedEntitiesByOffset(
                    level, active.payload().entities(), -active.lift()
            );
        }

        SERVER_SHIPS.put(server, new ServerShip(
                active.payload(),
                active.lift(),
                active.sourceBlockPositions(),
                true
        ));
        ShipAscentSavedData.get(server).setTrackedEntitiesAtSource(true);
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
     * Reads an original block shape for the moving collision body while
     * bypassing source-position suppression for this internal lookup only.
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
     * player. The client performs contact resolution; the server validates the
     * player against the actual moving surface before accepting motion state.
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
        AABB proximityBox = player.getBoundingBox().inflate(0.22);
        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            BlockPos pos = payload.anchor().offset(block.relativePos());
            if (!level.hasChunkAt(pos)) {
                continue;
            }

            VoxelShape shape = getSourceCollisionShape(
                    block.state(), level, pos, CollisionContext.of(player)
            );
            if (shape.isEmpty()) {
                continue;
            }

            boolean[] touching = {false};
            shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> {
                if (touching[0]) {
                    return;
                }
                AABB movingBox = new AABB(
                        pos.getX() + minX,
                        pos.getY() + minY + lift,
                        pos.getZ() + minZ,
                        pos.getX() + maxX,
                        pos.getY() + maxY + lift,
                        pos.getZ() + maxZ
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
     * Advance the collision body and resolve all nearby server entities after
     * their normal tick. Captured entity trees behave like Create contraption
     * passengers; unrelated entities are only moved when the swept collision
     * actually contacts the moving hull.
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
        double previousLift = active.lift();
        double nextLift = liftAt(payload, elapsedTicks);
        boolean entitiesAtSource = active.trackedEntitiesAtSource();

        if (level.getGameTime() % 10L == 0L) {
            for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
                if (block.state().is(ModBlocks.PILOT_SEAT)) {
                    PilotSeatController.ensureSeatHandle(
                            level, payload.anchor().offset(block.relativePos()), previousLift);
                }
            }
        }

        boolean movedPassengerTree = resolveNearbyEntities(level, payload, previousLift, nextLift);
        if (movedPassengerTree && entitiesAtSource) {
            entitiesAtSource = false;
            ShipAscentSavedData.get(server).setTrackedEntitiesAtSource(false);
        }

        SERVER_SHIPS.put(server, new ServerShip(
                payload,
                nextLift,
                active.sourceBlockPositions(),
                entitiesAtSource
        ));
    }

    private static boolean resolveNearbyEntities(
            ServerLevel level,
            ShipReplicaPayload payload,
            double previousLift,
            double nextLift
    ) {
        boolean movedPassengerTree = false;
        double liftDelta = nextLift - previousLift;

        // Every captured vehicle, mob and chair really moves with the ship, so it
        // can be clicked, mounted and dismounted during the whole flight.
        Set<UUID> captured = new HashSet<>(payload.entities());
        captured.addAll(PilotSeatController.mountIds(level));
        if (Math.abs(liftDelta) > MIN_LIFT_DELTA) {
            for (UUID entityId : captured) {
                Entity root = level.getEntity(entityId);
                // Item frames and paintings snap to the block grid when moved and
                // then break; they stay at the source and are drawn in the replica.
                if (root == null || root.isRemoved() || root.getVehicle() != null
                        || root instanceof BlockAttachedEntity
                        || !isOverShip(payload, root)) {
                    continue;
                }

                if (root.getSelfAndPassengers().anyMatch(Player.class::isInstance)
                        && !PilotSeatController.isPilotSeatMount(root)) {
                    resolveEntityAgainstShip(level, payload, root, previousLift, nextLift, true);
                } else {
                    root.setPos(root.getX(), root.getY() + liftDelta, root.getZ());
                    ((EntityMotionSyncInvoker) (Object) root).orbiscraft$markHurt();
                }
                positionPassengerTree(root);
                movedPassengerTree = true;
            }
        }

        AABB searchBounds = shipSearchBounds(payload, previousLift, nextLift);
        List<Entity> nearby = level.getEntities(
                (Entity) null,
                searchBounds,
                entity -> entity.isAlive()
                        && !(entity instanceof Player)
                        && entity.getVehicle() == null
                        // Items flag themselves noPhysics once they overlap a floor.
                        && (!entity.noPhysics || entity instanceof ItemEntity)
                        && !captured.contains(entity.getUUID())
                        && entity.getSelfAndPassengers().noneMatch(passenger -> passenger instanceof Player)
        );

        for (Entity entity : nearby) {
            resolveEntityAgainstShip(level, payload, entity, previousLift, nextLift, false);
        }
        return movedPassengerTree;
    }

    private static void positionPassengerTree(Entity vehicle) {
        for (Entity passenger : vehicle.getPassengers()) {
            PilotSeatController.positionPassenger(vehicle, passenger);
            positionPassengerTree(passenger);
        }
    }

    private static AABB shipSearchBounds(
            ShipReplicaPayload payload,
            double previousLift,
            double nextLift
    ) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;

        for (ShipReplicaPayload.BlockEntry block : payload.blocks()) {
            BlockPos pos = payload.anchor().offset(block.relativePos());
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }

        if (minX == Integer.MAX_VALUE) {
            return new AABB(0, 0, 0, 0, 0, 0);
        }

        double minLift = Math.min(previousLift, nextLift);
        double maxLift = Math.max(previousLift, nextLift);
        return new AABB(
                minX - 2.0,
                minY + minLift - 2.5,
                minZ - 2.0,
                maxX + 3.0,
                maxY + maxLift + 4.0,
                maxZ + 3.0
        );
    }

    private static void resolveEntityAgainstShip(
            ServerLevel level,
            ShipReplicaPayload payload,
            Entity entity,
            double previousLift,
            double nextLift,
            boolean capturedPassenger
    ) {
        if (entity == null || !entity.isAlive() || entity instanceof Player
                || (entity.noPhysics && !(entity instanceof ItemEntity) && !capturedPassenger)) {
            return;
        }

        double liftDelta = nextLift - previousLift;
        Vec3 currentPosition = entity.position();
        Vec3 previousPosition = new Vec3(entity.xo, entity.yo, entity.zo);
        Vec3 actualMovement = currentPosition.subtract(previousPosition);
        AABB startBounds = entity.getBoundingBox()
                .move(
                        previousPosition.x - currentPosition.x,
                        previousPosition.y - currentPosition.y,
                        previousPosition.z - currentPosition.z
                )
                .move(0.0, -previousLift, 0.0);
        Vec3 relativeMovement = actualMovement.subtract(0.0, liftDelta, 0.0);

        ShipCollisionResolver.Result resolution = ShipCollisionResolver.resolve(
                entity,
                level,
                payload,
                startBounds,
                relativeMovement,
                entity.maxUpStep()
        );

        if (!resolution.collided() && !capturedPassenger) {
            return;
        }

        // A captured entity that is in mid-air remains attached like a
        // contraption passenger. An entity actually contacting the hull uses
        // the resolved local movement plus the ship's contact-point motion.
        Vec3 targetPosition = resolution.collided()
                ? previousPosition.add(resolution.movement()).add(0.0, liftDelta, 0.0)
                : currentPosition.add(0.0, liftDelta, 0.0);

        boolean positionCorrected = targetPosition.distanceToSqr(currentPosition) > 1.0E-9;
        if (positionCorrected) {
            entity.setPos(targetPosition.x, targetPosition.y, targetPosition.z);
        }

        Vec3 velocity = entity.getDeltaMovement();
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
        if (resolution.grounded()) {
            entity.setOnGround(true);
            entity.fallDistance = 0.0F;
            if (velocity.y < 0.0) {
                velocity = new Vec3(velocity.x, 0.0, velocity.z);
                motionCorrected = true;
            }
        }

        if (motionCorrected) {
            entity.setDeltaMovement(velocity);
        }
        if (positionCorrected || motionCorrected || resolution.collided()) {
            ((EntityMotionSyncInvoker) (Object) entity).orbiscraft$markHurt();
        }
    }

    private static boolean moveCapturedEntitiesByOffset(
            ServerLevel level,
            List<UUID> entityIds,
            double verticalOffset
    ) {
        if (level == null || Math.abs(verticalOffset) <= MIN_LIFT_DELTA || entityIds.isEmpty()) {
            return false;
        }

        boolean movedAny = false;
        for (UUID id : entityIds) {
            Entity root = level.getEntity(id);
            if (root == null || root.isRemoved() || root.getVehicle() != null
                    || root instanceof BlockAttachedEntity) {
                continue;
            }

            // Move the vehicle root once and let each vehicle position its
            // passengers natively. Never setPos() every passenger independently.
            root.setPos(root.getX(), root.getY() + verticalOffset, root.getZ());
            ((EntityMotionSyncInvoker) (Object) root).orbiscraft$markHurt();
            positionPassengerTree(root);
            movedAny = true;
        }
        return movedAny;
    }

    private static ServerLevel findLevel(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (dimension.equals(level.dimension().identifier().toString())) {
                return level;
            }
        }
        return null;
    }

    /**
     * Places a player who joins during ascent at the matching lift of the
     * moving deck. The local client continues normal movement afterwards.
     */
    public static void synchronizeJoiningPlayer(ServerLevel level, ServerPlayer player) {
        ServerShip active = SERVER_SHIPS.get(level.getServer());
        if (active == null
                || !active.payload().dimension().equals(level.dimension().identifier().toString())
                || active.lift() <= MIN_LIFT_DELTA) {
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
            BlockPos pos = payload.anchor().offset(block.relativePos());
            if (!level.hasChunkAt(pos)) {
                continue;
            }

            VoxelShape shape = getSourceCollisionShape(
                    block.state(), level, pos, CollisionContext.of(player)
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
     * Appends the translated ship's collision shapes to vanilla's collider list.
     * The shared swept resolver remains responsible for entity contact response.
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

        AABB searchBox = movementQueryBox(source, queryBox);
        CollisionContext context = CollisionContext.of(source);
        List<VoxelShape> collisions = new ArrayList<>();

        for (ShipReplicaPayload.BlockEntry block : active.payload().blocks()) {
            BlockPos sourcePos = active.payload().anchor().offset(block.relativePos());
            double blockX = sourcePos.getX();
            double blockY = sourcePos.getY() + active.lift();
            double blockZ = sourcePos.getZ();
            if (searchBox.maxX <= blockX || searchBox.minX >= blockX + 1.0
                    || searchBox.maxY <= blockY || searchBox.minY >= blockY + 1.0
                    || searchBox.maxZ <= blockZ || searchBox.minZ >= blockZ + 1.0
                    || !level.hasChunkAt(sourcePos)) {
                continue;
            }

            VoxelShape localShape = getSourceCollisionShape(
                    block.state(), level, sourcePos, context
            );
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

    private static AABB movementQueryBox(Entity source, AABB queryBox) {
        return source == null
                ? queryBox.inflate(0.25)
                : queryBox.expandTowards(source.getDeltaMovement()).inflate(0.25);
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
            return new ActiveGeometry(payload, clientLift(level, payload));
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

    private static void carrySupportedPlayers(
            ServerLevel level,
            ShipReplicaPayload payload,
            double previousLift,
            double liftDelta,
            boolean includeJumping
    ) {
        AABB bounds = shipSearchBounds(payload, previousLift, previousLift)
                .inflate(0.0, includeJumping ? 2.5 : 0.30, 0.0);

        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level || player.getVehicle() != null
                    || !player.getBoundingBox().intersects(bounds)) {
                continue;
            }

            double supportLift = findSupportedLift(level, payload, player, previousLift);
            if (supportLift >= 0.0) {
                movePlayerWithShip(player, liftDelta);
            }
        }
    }

    private static void movePlayerWithShip(ServerPlayer player, double verticalDelta) {
        if (Math.abs(verticalDelta) <= MIN_LIFT_DELTA) {
            return;
        }

        Vec3 velocity = player.getDeltaMovement();
        player.teleportRelative(0.0, verticalDelta, 0.0);
        if (velocity.y < 0.0) {
            velocity = new Vec3(velocity.x, 0.0, velocity.z);
        }
        player.setDeltaMovement(velocity);
    }

    private static double liftAt(ShipReplicaPayload payload, double elapsedTicks) {
        return payload.ascentHeight()
                * ShipAscentCurve.easedProgress(elapsedTicks, payload.ascentDurationTicks());
    }

    private record ActiveGeometry(ShipReplicaPayload payload, double lift) {
    }

    private record ServerShip(
            ShipReplicaPayload payload,
            double lift,
            Set<Long> sourceBlockPositions,
            boolean trackedEntitiesAtSource
    ) {
    }

    private record ClientShip(ShipReplicaPayload payload, Set<Long> sourceBlockPositions) {
    }
}
