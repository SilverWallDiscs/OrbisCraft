package dev.silverwall.orbiscraft.block;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.silverwall.orbiscraft.network.PilotSeatMapPayload;
import dev.silverwall.orbiscraft.registry.ModBlocks;
import dev.silverwall.orbiscraft.space.StarSystemSavedData;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.AABB;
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
    public static final String PILOT_SEAT_HANDLE_TAG = "orbiscraft_pilot_seat_handle";
    // Vanilla seats a player 0.6 blocks below the top of the 1-block-tall
    // Interaction mount, on both sides. Lower the mount so the hips rest on
    // the cushion (7.5 / 16 high, centered at Z = 7 / 16).
    private static final double MOUNT_Y_OFFSET = 7.5D / 16.0D - 1.0D;
    private static final double SEAT_CENTER_Z_OFFSET = 7.0D / 16.0D;
    private static final Map<UUID, Entity> ACTIVE_MOUNTS = new HashMap<>();

    private PilotSeatController() {
    }

    public static boolean isPilotSeatMount(Entity entity) {
        return entity != null && entity.entityTags().contains(PILOT_SEAT_MOUNT_TAG);
    }

    public static BlockPos seatBlockPosition(Entity mount) {
        return BlockPos.containing(mount.getX(), mount.getY() - MOUNT_Y_OFFSET + 0.01D, mount.getZ());
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(PilotSeatController::tickMounts);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> clearMounts());
        // Right-clicking the chair's entity (also while the ship is flying) sits you down.
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() || hand != InteractionHand.MAIN_HAND || player.isSpectator()
                    || player.isShiftKeyDown() || player.isPassenger()
                    || !isPilotSeatMount(entity) || !entity.getPassengers().isEmpty()) {
                return InteractionResult.PASS;
            }
            return player.startRiding(entity, true, true)
                    ? InteractionResult.SUCCESS : InteractionResult.PASS;
        });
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

        Entity mount = createMount(serverLevel, seatPos, 0.0D);
        if (mount == null) {
            sendMountFailure(serverPlayer);
            return;
        }

        if (!serverPlayer.startRiding(mount, true, true)) {
            mount.discard();
            sendMountFailure(serverPlayer);
            return;
        }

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

    private static Entity createMount(ServerLevel level, BlockPos seatPos, double lift) {
        Entity mount = EntityTypes.INTERACTION.create(level, EntitySpawnReason.TRIGGERED);
        if (mount == null) return null;

        // The Blockbench chair faces north. Its invisible mount is kept still
        // so directional input cannot drive the player away from the seat.
        mount.setPos(seatPos.getX() + 0.5D, seatPos.getY() + MOUNT_Y_OFFSET + lift,
                seatPos.getZ() + SEAT_CENTER_Z_OFFSET);
        mount.setYRot(180.0F);
        mount.setXRot(0.0F);
        mount.setNoGravity(true);
        mount.noPhysics = true;
        mount.setInvisible(true);
        mount.setSilent(true);
        mount.setPermanentlyInvulnerable(true);
        mount.addTag(PILOT_SEAT_MOUNT_TAG);
        mount.setDeltaMovement(Vec3.ZERO);
        return level.addFreshEntity(mount) ? mount : null;
    }

    /** Makes sure every chair of a flying ship has a clickable entity at its lifted position. */
    static void ensureSeatHandle(ServerLevel level, BlockPos seatPos, double lift) {
        AABB area = new AABB(seatPos).move(0.0D, lift, 0.0D).inflate(0.0D, 1.0D, 0.0D);
        List<Entity> existing = level.getEntities((Entity) null, area,
                entity -> entity.isAlive() && isPilotSeatMount(entity));
        if (!existing.isEmpty()) {
            existing.forEach(mount -> ACTIVE_MOUNTS.putIfAbsent(mount.getUUID(), mount));
            return;
        }
        Entity mount = createMount(level, seatPos, lift);
        if (mount != null) {
            mount.addTag(PILOT_SEAT_HANDLE_TAG);
            ACTIVE_MOUNTS.put(mount.getUUID(), mount);
        }
    }

    static List<UUID> mountIds(ServerLevel level) {
        return ACTIVE_MOUNTS.values().stream()
                .filter(mount -> mount.level() == level)
                .map(Entity::getUUID)
                .toList();
    }

    private static void sendMountFailure(ServerPlayer player) {
        player.sendSystemMessage(
                Component.translatable("message.orbiscraft.pilot_seat.mount_failed"), true
        );
    }

    private static void tickMounts(MinecraftServer server) {
        // Empty chairs must survive a flight so passengers can sit back down.
        boolean flying = ShipAscentSavedData.get(server).isActive();
        Iterator<Map.Entry<UUID, Entity>> iterator = ACTIVE_MOUNTS.entrySet().iterator();
        while (iterator.hasNext()) {
            Entity mount = iterator.next().getValue();
            if (!mount.isAlive() || (!flying && mount.getPassengers().isEmpty())) {
                if (mount.isAlive()) mount.discard();
                iterator.remove();
            } else {
                mount.setDeltaMovement(Vec3.ZERO);
            }
        }
    }

    /** Seats use vanilla passenger placement, so client and server always agree. */
    public static void positionPassenger(Entity mount, Entity passenger) {
        mount.positionRider(passenger);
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
