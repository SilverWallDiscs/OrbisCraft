package dev.silverwall.orbiscraft.block;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import dev.silverwall.orbiscraft.network.PilotSeatMapPayload;
import dev.silverwall.orbiscraft.registry.ModBlocks;
import dev.silverwall.orbiscraft.space.StarSystemSavedData;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Server-side mounting and map synchronization for the pilot chair. */
public final class PilotSeatController {
    public static final String PILOT_SEAT_MOUNT_TAG = "orbiscraft_pilot_seat_mount";
    private static final double MOUNT_Y_OFFSET = 1.0D;
    // Blockbench cushion top: 7.5 / 16 blocks; cushion center is at Z=7 / 16.
    private static final double SEAT_SURFACE_Y_OFFSET = 7.5D / 16.0D;
    private static final double SEAT_CENTER_Z_OFFSET = 7.0D / 16.0D;
    private static final Map<UUID, Entity> ACTIVE_MOUNTS = new HashMap<>();

    private PilotSeatController() {
    }

    public static boolean isPilotSeatMount(Entity entity) {
        return entity != null && entity.entityTags().contains(PILOT_SEAT_MOUNT_TAG);
    }

    public static BlockPos seatBlockPosition(Entity mount) {
        return BlockPos.containing(mount.getX(), mount.getY() - MOUNT_Y_OFFSET, mount.getZ());
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> tickMounts());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> clearMounts());
    }

    public static void use(Level level, BlockPos seatPos, Player player) {
        if (!(level instanceof ServerLevel serverLevel)
                || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        if (serverPlayer.isShiftKeyDown()) {
            ShipValidator.validateAndNotify(level, seatPos, serverPlayer);
            return;
        }

        if (serverPlayer.isPassenger()) {
            serverPlayer.sendSystemMessage(
                    Component.translatable("message.orbiscraft.pilot_seat.already_seated"), true
            );
            return;
        }

        if (!level.getBlockState(seatPos).is(ModBlocks.PILOT_SEAT)) {
            return;
        }

        Entity mount = EntityTypes.INTERACTION.create(serverLevel, EntitySpawnReason.TRIGGERED);
        if (mount == null) {
            sendMountFailure(serverPlayer);
            return;
        }

        // The Blockbench chair faces north. Its invisible mount is kept still
        // so directional input cannot drive the player away from the seat.
        mount.setPos(seatPos.getX() + 0.5D, seatPos.getY() + 1.0D, seatPos.getZ() + 0.5D);
        mount.setYRot(180.0F);
        mount.setXRot(0.0F);
        mount.setNoGravity(true);
        mount.noPhysics = true;
        mount.setInvisible(true);
        mount.setSilent(true);
        mount.setPermanentlyInvulnerable(true);
        mount.addTag(PILOT_SEAT_MOUNT_TAG);
        mount.setDeltaMovement(Vec3.ZERO);

        if (!serverLevel.addFreshEntity(mount)) {
            sendMountFailure(serverPlayer);
            return;
        }

        if (!serverPlayer.startRiding(mount, true, true)) {
            mount.discard();
            sendMountFailure(serverPlayer);
            return;
        }

        positionPassenger(mount, serverPlayer);
        serverPlayer.setYRot(180.0F);
        serverPlayer.setXRot(0.0F);
        ACTIVE_MOUNTS.put(mount.getUUID(), mount);

        StarSystemSavedData.StarSystem home =
                StarSystemSavedData.initialize(serverLevel.getServer()).system(0);
        if (home != null) {
            PilotSeatMapPayload payload = new PilotSeatMapPayload(
                    home.name(),
                    home.starClass(),
                    serverLevel.dimension().equals(Level.OVERWORLD),
                    home.planets().stream().map(planet ->
                            new PilotSeatMapPayload.PlanetData(
                                    planet.name(),
                                    planet.orbitRadius(),
                                    planet.moons().stream().map(moon ->
                                            new PilotSeatMapPayload.MoonData(
                                                    moon.name(),
                                                    moon.orbitRadius()
                                            )
                                    ).toList()
                            )
                    ).toList()
            );
            ServerPlayNetworking.send(serverPlayer, payload);
        }

        serverPlayer.sendSystemMessage(
                Component.translatable("message.orbiscraft.pilot_seat.mounted"), true
        );
    }

    private static void sendMountFailure(ServerPlayer player) {
        player.sendSystemMessage(
                Component.translatable("message.orbiscraft.pilot_seat.mount_failed"), true
        );
    }

    private static void tickMounts() {
        Iterator<Map.Entry<UUID, Entity>> iterator = ACTIVE_MOUNTS.entrySet().iterator();
        while (iterator.hasNext()) {
            Entity mount = iterator.next().getValue();
            if (!mount.isAlive() || mount.getPassengers().isEmpty()) {
                if (mount.isAlive()) mount.discard();
                iterator.remove();
            } else {
                mount.setDeltaMovement(Vec3.ZERO);
                for (Entity passenger : mount.getPassengers()) {
                    positionPassenger(mount, passenger);
                }
            }
        }
    }

    /**
     * Preserves native riding for all vehicles and pins the pilot mount's rider
     * to the modeled cushion rather than Interaction's generic passenger height.
     */
    public static void positionPassenger(Entity mount, Entity passenger) {
        if (isPilotSeatMount(mount)) {
            BlockPos seatPos = seatBlockPosition(mount);
            passenger.setPos(
                    seatPos.getX() + 0.5D,
                    seatPos.getY() + SEAT_SURFACE_Y_OFFSET,
                    seatPos.getZ() + SEAT_CENTER_Z_OFFSET
            );
            passenger.setDeltaMovement(Vec3.ZERO);
            passenger.fallDistance = 0.0F;
        } else {
            mount.positionRider(passenger);
        }
        ((dev.silverwall.orbiscraft.mixin.EntityMotionSyncInvoker) (Object) passenger)
                .orbiscraft$markHurt();
    }

    private static void clearMounts() {
        for (Entity mount : ACTIVE_MOUNTS.values()) {
            if (mount.isAlive()) mount.discard();
        }
        ACTIVE_MOUNTS.clear();
    }
}
