package dev.silverwall.nocraftsky.mixin;

import dev.silverwall.nocraftsky.world.ChunkLoadingHelper;
import dev.silverwall.nocraftsky.world.Planet;
import dev.silverwall.nocraftsky.world.SectorTracker;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin that handles wrap-around teleportation when a player crosses planet boundaries.
 */
@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerEntityMixin {

    @Inject(method = "tick", at = @At("HEAD"))
    private void onTick(CallbackInfo ci) {
        ServerPlayerEntity player = (ServerPlayerEntity) (Object) this;
        ServerWorld world = player.getServerWorld();

        // Update the player's current sector
        SectorTracker.updateSector(player);

        // Get the planet the player is currently on
        Planet currentPlanet = SectorTracker.getCurrentPlanet(player);
        if (currentPlanet == null) {
            // Player is in void space between planets — no wrap-around
            return;
        }

        // Check if player needs wrap-around on this planet
        Vec3d pos = player.getPos();
        BlockPos wrappedPos = currentPlanet.wrapAround(pos.x, pos.z);

        if (wrappedPos != null) {
            // Pre-load chunks at destination to avoid black screen
            ChunkPos destChunk = new ChunkPos(wrappedPos.getX() >> 4, wrappedPos.getZ() >> 4);
            ChunkLoadingHelper.forceLoadChunk(world, destChunk.x, destChunk.z);

            // Preserve velocity and rotation
            Vec3d velocity = player.getVelocity();
            float yaw = player.getYaw();
            float pitch = player.getPitch();

            player.teleport(world, wrappedPos.getX() + 0.5, pos.y, wrappedPos.getZ() + 0.5, yaw, pitch);
            player.setVelocity(velocity);
        }
    }
}
