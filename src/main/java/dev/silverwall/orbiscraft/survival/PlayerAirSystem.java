package dev.silverwall.orbiscraft.survival;

import com.mojang.serialization.Codec;
import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.block.RoomScanTracker;
import dev.silverwall.orbiscraft.registry.ModBiomeTags;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * Server-authoritative personal air reserve for environments without a
 * breathable atmosphere. A pressurized room restores the reserve immediately.
 *
 * This is intentionally separate from vanilla's underwater air supply:
 * vanilla automatically replenishes that value whenever the player is not
 * submerged, which would make it unsuitable for vacuum survival.
 */
public final class PlayerAirSystem {
    public static final int MAX_AIR = 300;
    public static final int AIR_UPDATE_INTERVAL_TICKS = 5;
    public static final int AIR_PER_UPDATE = AIR_UPDATE_INTERVAL_TICKS;
    public static final int DAMAGE_INTERVAL_TICKS = 40;
    public static final float DAMAGE_AMOUNT = 2.0F;

    public static final AttachmentType<Integer> AIR_SUPPLY = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "player_air"),
            builder -> builder
                    .initializer(() -> MAX_AIR)
                    .persistent(Codec.INT)
                    .syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly())
    );

    private PlayerAirSystem() {
    }

    public static void register() {
        ServerTickEvents.END_LEVEL_TICK.register(PlayerAirSystem::tickLevel);
    }

    /**
     * Shared environment predicate used by both the server simulation and the
     * client HUD. The dedicated space dimension is always airless; datapacks
     * can mark additional planet biomes through orbiscraft:no_atmosphere.
     */
    public static boolean hasNoAtmosphere(Level level, BlockPos position) {
        return level != null
                && position != null
                && (level.dimension().equals(ModDimensions.SPACE)
                    || level.getBiome(position).is(ModBiomeTags.NO_ATMOSPHERE));
    }

    private static void tickLevel(ServerLevel level) {
        long gameTime = level.getGameTime();
        if (gameTime % AIR_UPDATE_INTERVAL_TICKS != 0L) {
            return;
        }

        for (ServerPlayer player : level.players()) {
            BlockPos playerPosition = player.blockPosition();
            boolean hostileEnvironment = hasNoAtmosphere(level, playerPosition);

            if (!hostileEnvironment || player.isCreative() || player.isSpectator()) {
                refillIfNeeded(player);
                continue;
            }

            if (RoomScanTracker.isPositionInOxygenatedRoom(level, playerPosition)) {
                refillIfNeeded(player);
                continue;
            }

            int currentAir = player.getAttachedOrCreate(AIR_SUPPLY);
            int nextAir = Math.max(0, currentAir - AIR_PER_UPDATE);
            if (nextAir != currentAir) {
                player.setAttached(AIR_SUPPLY, nextAir);
            }

            // One heart every two seconds after the personal reserve is empty.
            if (nextAir == 0 && gameTime % DAMAGE_INTERVAL_TICKS == 0L) {
                player.hurtServer(level, level.damageSources().drown(), DAMAGE_AMOUNT);
            }
        }
    }

    private static void refillIfNeeded(ServerPlayer player) {
        Integer currentAir = player.getAttached(AIR_SUPPLY);
        if (currentAir == null || currentAir < MAX_AIR) {
            player.setAttached(AIR_SUPPLY, MAX_AIR);
        }
    }
}
