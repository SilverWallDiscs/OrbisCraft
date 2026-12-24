package dev.silverwall.orbiscraft.block;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.mixin.EntityMotionSyncInvoker;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Captures online occupants of a connected ship and moves them only after
 * the destination structure has been durably committed.
 */
public final class ShipPlayerTransfer {
    private static final double MAX_ABOVE_DECK = 2.75;
    private static final double SUPPORT_EPSILON = 0.35;

    private ShipPlayerTransfer() {
    }

    public static List<Snapshot> capture(
            ServerLevel level,
            BlockPos sourceAnchor,
            List<BlockPos> relativeBlocks
    ) {
        if (level == null || sourceAnchor == null || relativeBlocks == null || relativeBlocks.isEmpty()) {
            return List.of();
        }

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        List<BlockPos> shipBlocks = new ArrayList<>(relativeBlocks.size());
        for (BlockPos relative : relativeBlocks) {
            BlockPos position = sourceAnchor.offset(relative);
            shipBlocks.add(position);
            minX = Math.min(minX, position.getX());
            minY = Math.min(minY, position.getY());
            minZ = Math.min(minZ, position.getZ());
            maxX = Math.max(maxX, position.getX());
            maxY = Math.max(maxY, position.getY());
            maxZ = Math.max(maxZ, position.getZ());
        }

        AABB shipBounds = new AABB(
                minX, minY, minZ,
                maxX + 1.0, maxY + 1.0, maxZ + 1.0
        );
        List<Snapshot> occupants = new ArrayList<>();
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level || !player.isAlive() || player.isSpectator() || player.noPhysics) {
                continue;
            }
            if (!isAboard(level, player, shipBlocks, shipBounds)) {
                continue;
            }

            Vec3 position = player.position();
            UUID vehicleId = player.getVehicle() == null ? null : player.getVehicle().getUUID();
            occupants.add(new Snapshot(
                    player.getUUID(),
                    new Vec3(
                            position.x - sourceAnchor.getX(),
                            position.y - sourceAnchor.getY(),
                            position.z - sourceAnchor.getZ()
                    ),
                    player.getDeltaMovement(),
                    player.getYRot(),
                    player.getXRot(),
                    player.onGround(),
                    player.fallDistance,
                    vehicleId
            ));
        }

        OrbisCraft.LOGGER.info(
                "Ship player transfer: captured {} online occupants from {} at {}.",
                occupants.size(),
                level.dimension().identifier(),
                sourceAnchor
        );
        return List.copyOf(occupants);
    }

    /**
     * Captures players against the translated, moving deck while reading the
     * actual block collision shapes from the untouched source structure.
     * The virtual anchor may be above the Overworld build ceiling; no world
     * blocks or chunks are queried at those virtual coordinates.
     */
    public static List<Snapshot> captureAtVirtualAnchor(
            ServerLevel level,
            BlockPos sourceAnchor,
            BlockPos virtualAnchor,
            List<BlockPos> relativeBlocks
    ) {
        if (level == null || sourceAnchor == null || virtualAnchor == null
                || relativeBlocks == null || relativeBlocks.isEmpty()) {
            return List.of();
        }

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        List<BlockPos> sourceBlocks = new ArrayList<>(relativeBlocks.size());
        List<BlockPos> virtualBlocks = new ArrayList<>(relativeBlocks.size());
        for (BlockPos relative : relativeBlocks) {
            BlockPos sourcePos = sourceAnchor.offset(relative);
            BlockPos virtualPos = virtualAnchor.offset(relative);
            sourceBlocks.add(sourcePos);
            virtualBlocks.add(virtualPos);
            minX = Math.min(minX, virtualPos.getX());
            minY = Math.min(minY, virtualPos.getY());
            minZ = Math.min(minZ, virtualPos.getZ());
            maxX = Math.max(maxX, virtualPos.getX());
            maxY = Math.max(maxY, virtualPos.getY());
            maxZ = Math.max(maxZ, virtualPos.getZ());
        }

        AABB shipBounds = new AABB(
                minX, minY, minZ,
                maxX + 1.0, maxY + 1.0, maxZ + 1.0
        );
        List<Snapshot> occupants = new ArrayList<>();
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level || !player.isAlive() || player.isSpectator() || player.noPhysics
                    || !isAboardAtVirtualAnchor(level, player, sourceBlocks, virtualBlocks, shipBounds)) {
                continue;
            }

            Vec3 position = player.position();
            UUID vehicleId = player.getVehicle() == null ? null : player.getVehicle().getUUID();
            occupants.add(new Snapshot(
                    player.getUUID(),
                    new Vec3(
                            position.x - virtualAnchor.getX(),
                            position.y - virtualAnchor.getY(),
                            position.z - virtualAnchor.getZ()
                    ),
                    player.getDeltaMovement(),
                    player.getYRot(),
                    player.getXRot(),
                    player.onGround(),
                    player.fallDistance,
                    vehicleId
            ));
        }

        OrbisCraft.LOGGER.info(
                "Ship player transfer: captured {} occupants on virtual deck at {} (source {} at {}).",
                occupants.size(),
                virtualAnchor,
                level.dimension().identifier(),
                sourceAnchor
        );
        return List.copyOf(occupants);
    }

    private static boolean isAboardAtVirtualAnchor(
            ServerLevel level,
            ServerPlayer player,
            List<BlockPos> sourceBlocks,
            List<BlockPos> virtualBlocks,
            AABB virtualShipBounds
    ) {
        Entity vehicle = player.getVehicle();
        if (vehicle != null
                && virtualShipBounds.inflate(0.25, 1.5, 0.25).intersects(vehicle.getBoundingBox())) {
            return true;
        }

        AABB playerBounds = player.getBoundingBox();
        for (int index = 0; index < sourceBlocks.size(); index++) {
            BlockPos sourcePos = sourceBlocks.get(index);
            if (!level.hasChunkAt(sourcePos)) {
                continue;
            }
            VoxelShape shape = ShipCollisionManager.getSourceCollisionShape(
                    level.getBlockState(sourcePos),
                    level,
                    sourcePos,
                    CollisionContext.of(player)
            );
            if (shape.isEmpty()) {
                continue;
            }

            BlockPos virtualPos = virtualBlocks.get(index);
            boolean[] supported = {false};
            shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> {
                if (supported[0]) {
                    return;
                }
                double surfaceY = virtualPos.getY() + maxY;
                double distanceAboveSurface = playerBounds.minY - surfaceY;
                if (distanceAboveSurface < -SUPPORT_EPSILON
                        || distanceAboveSurface > MAX_ABOVE_DECK) {
                    return;
                }

                double surfaceMinX = virtualPos.getX() + minX;
                double surfaceMaxX = virtualPos.getX() + maxX;
                double surfaceMinZ = virtualPos.getZ() + minZ;
                double surfaceMaxZ = virtualPos.getZ() + maxZ;
                supported[0] = playerBounds.maxX > surfaceMinX + 0.015
                        && playerBounds.minX < surfaceMaxX - 0.015
                        && playerBounds.maxZ > surfaceMinZ + 0.015
                        && playerBounds.minZ < surfaceMaxZ - 0.015;
            });
            if (supported[0]) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAboard(
            ServerLevel level,
            ServerPlayer player,
            List<BlockPos> shipBlocks,
            AABB shipBounds
    ) {
        Entity vehicle = player.getVehicle();
        if (vehicle != null
                && shipBounds.inflate(0.25, 1.5, 0.25).intersects(vehicle.getBoundingBox())) {
            return true;
        }

        AABB playerBounds = player.getBoundingBox();
        for (BlockPos blockPos : shipBlocks) {
            if (!level.hasChunkAt(blockPos)) {
                continue;
            }
            VoxelShape shape = ShipCollisionManager.getSourceCollisionShape(
                    level.getBlockState(blockPos),
                    level,
                    blockPos,
                    CollisionContext.of(player)
            );
            if (shape.isEmpty()) {
                continue;
            }

            boolean[] supported = {false};
            shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> {
                if (supported[0]) {
                    return;
                }
                double surfaceY = blockPos.getY() + maxY;
                double distanceAboveSurface = playerBounds.minY - surfaceY;
                if (distanceAboveSurface < -SUPPORT_EPSILON
                        || distanceAboveSurface > MAX_ABOVE_DECK) {
                    return;
                }

                double surfaceMinX = blockPos.getX() + minX;
                double surfaceMaxX = blockPos.getX() + maxX;
                double surfaceMinZ = blockPos.getZ() + minZ;
                double surfaceMaxZ = blockPos.getZ() + maxZ;
                supported[0] = playerBounds.maxX > surfaceMinX + 0.015
                        && playerBounds.minX < surfaceMaxX - 0.015
                        && playerBounds.maxZ > surfaceMinZ + 0.015
                        && playerBounds.minZ < surfaceMaxZ - 0.015;
            });
            if (supported[0]) {
                return true;
            }
        }
        return false;
    }

    public static TransferResult transfer(
            net.minecraft.server.MinecraftServer server,
            ServerLevel sourceLevel,
            ServerLevel destinationLevel,
            BlockPos destinationAnchor,
            List<Snapshot> occupants,
            List<UUID> sourceEntityIds,
            List<UUID> destinationEntityIds
    ) {
        if (server == null || sourceLevel == null || destinationLevel == null
                || occupants == null || occupants.isEmpty()) {
            return TransferResult.EMPTY;
        }

        Map<UUID, UUID> entityIds = mapEntityIds(sourceEntityIds, destinationEntityIds);
        Map<UUID, ServerPlayer> movedPlayers = new LinkedHashMap<>();
        for (Snapshot snapshot : occupants) {
            ServerPlayer player = server.getPlayerList().getPlayer(snapshot.playerId());
            if (player == null || !player.isAlive()) {
                continue;
            }
            if (player.level() == destinationLevel) {
                // Idempotent recovery: this player may have crossed dimensions
                // immediately before a crash. Do not teleport them a second time.
                movedPlayers.put(snapshot.playerId(), player);
                continue;
            }
            if (player.level() != sourceLevel) {
                continue;
            }

            Vec3 targetPosition = snapshot.destinationPosition(destinationAnchor);
            TeleportTransition transition = new TeleportTransition(
                    destinationLevel,
                    targetPosition,
                    snapshot.velocity(),
                    snapshot.yaw(),
                    snapshot.pitch(),
                    TeleportTransition.DO_NOTHING
            );

            try {
                // Keep player identity and connection; vanilla handles the
                // cross-dimension network transition and client synchronization.
                player.stopRiding();
                ServerPlayer transferred = player.teleport(transition);
                if (transferred == null || transferred.level() != destinationLevel) {
                    OrbisCraft.LOGGER.error(
                            "Ship player transfer: teleport failed for {} ({}).",
                            player.getName().getString(),
                            snapshot.playerId()
                    );
                    continue;
                }

                transferred.setDeltaMovement(snapshot.velocity());
                transferred.setOnGround(snapshot.onGround());
                transferred.fallDistance = snapshot.fallDistance();
                movedPlayers.put(snapshot.playerId(), transferred);
                transferred.sendSystemMessage(Component.translatable(
                        "message.orbiscraft.ship.travel.player_transferred"
                ));
            } catch (RuntimeException exception) {
                OrbisCraft.LOGGER.error(
                        "Ship player transfer: could not move player {} to {}.",
                        snapshot.playerId(),
                        destinationLevel.dimension().identifier(),
                        exception
                );
            }
        }

        int restoredPassengers = 0;
        for (Snapshot snapshot : occupants) {
            UUID vehicleId = snapshot.vehicleId();
            ServerPlayer passenger = movedPlayers.get(snapshot.playerId());
            if (vehicleId == null || passenger == null) {
                continue;
            }

            Entity destinationVehicle = movedPlayers.get(vehicleId);
            if (destinationVehicle == null) {
                UUID clonedVehicleId = entityIds.get(vehicleId);
                if (clonedVehicleId != null) {
                    destinationVehicle = destinationLevel.getEntity(clonedVehicleId);
                }
            }
            if (destinationVehicle == null || !destinationVehicle.isAlive()
                    || destinationVehicle.level() != destinationLevel) {
                OrbisCraft.LOGGER.warn(
                        "Ship player transfer: vehicle {} for player {} was not found at destination; keeping the passenger pending.",
                        vehicleId,
                        snapshot.playerId()
                );
                movedPlayers.remove(snapshot.playerId());
                continue;
            }

            if (PilotSeatController.isPilotSeatMount(destinationVehicle)) {
                passenger.stopRiding();
                BlockPos seatPos = PilotSeatController.seatBlockPosition(destinationVehicle);
                passenger.setPos(destinationVehicle.getX(), seatPos.getY() + 1.0D,
                        destinationVehicle.getZ());
                passenger.setDeltaMovement(Vec3.ZERO);
                passenger.setYRot(snapshot.yaw());
                passenger.setXRot(snapshot.pitch());
                passenger.setOnGround(true);
                passenger.fallDistance = 0.0F;
                ((EntityMotionSyncInvoker) (Object) passenger).orbiscraft$markHurt();
                restoredPassengers++;
                continue;
            }

            if (passenger.getVehicle() == destinationVehicle) {
                restoredPassengers++;
                continue;
            }
            if (passenger.startRiding(destinationVehicle, true, true)) {
                restoredPassengers++;
            } else {
                OrbisCraft.LOGGER.warn(
                        "Ship player transfer: could not restore passenger {} on vehicle {}; keeping the passenger pending.",
                        snapshot.playerId(),
                        vehicleId
                );
                movedPlayers.remove(snapshot.playerId());
            }
        }

        OrbisCraft.LOGGER.info(
                "Ship player transfer: moved {}/{} connected occupants and restored {} passenger links.",
                movedPlayers.size(),
                occupants.size(),
                restoredPassengers
        );
        return new TransferResult(List.copyOf(movedPlayers.keySet()));
    }

    public record TransferResult(List<UUID> playerIds) {
        private static final TransferResult EMPTY = new TransferResult(List.of());

        public TransferResult {
            playerIds = List.copyOf(playerIds);
        }

        public int count() {
            return playerIds.size();
        }
    }

    private static Map<UUID, UUID> mapEntityIds(
            List<UUID> sourceEntityIds,
            List<UUID> destinationEntityIds
    ) {
        if (sourceEntityIds == null || destinationEntityIds == null
                || sourceEntityIds.size() != destinationEntityIds.size()) {
            return Map.of();
        }
        Map<UUID, UUID> mapping = new HashMap<>();
        for (int index = 0; index < sourceEntityIds.size(); index++) {
            mapping.put(sourceEntityIds.get(index), destinationEntityIds.get(index));
        }
        return Map.copyOf(mapping);
    }

    public record Snapshot(
            UUID playerId,
            Vec3 relativePosition,
            Vec3 velocity,
            float yaw,
            float pitch,
            boolean onGround,
            double fallDistance,
            UUID vehicleId
    ) {
        public Vec3 destinationPosition(BlockPos destinationAnchor) {
            return new Vec3(
                    destinationAnchor.getX() + relativePosition.x,
                    destinationAnchor.getY() + relativePosition.y,
                    destinationAnchor.getZ() + relativePosition.z
            );
        }

        public ChunkPos destinationChunk(BlockPos destinationAnchor) {
            Vec3 position = destinationPosition(destinationAnchor);
            BlockPos targetBlock = BlockPos.containing(position.x, position.y, position.z);
            return new ChunkPos(targetBlock.getX() >> 4, targetBlock.getZ() >> 4);
        }
    }
}
