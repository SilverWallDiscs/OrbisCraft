package dev.silverwall.nocraftsky.mixin;

import dev.silverwall.nocraftsky.config.NoCraftsSkyConfig;
import dev.silverwall.nocraftsky.world.ChunkLoadingHelper;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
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

        // Only apply wrap-around in our custom dimension (or overworld if using planet generator)
        // For now, apply it everywhere — Phase 3 will add per-planet checks
        
        NoCraftsSkyConfig config = NoCraftsSkyConfig.getInstance();
        int planetSize = config.planetSize;

        Vec3d pos = player.getPos();
        double x = pos.x;
        double z = pos.z;
        double y = pos.y;

        boolean wrapped = false;
        double newX = x;
        double newZ = z;

        // Check X axis
        if (x < 0) {
            newX = planetSize + (x % planetSize);
            wrapped = true;
        } else if (x >= planetSize) {
            newX = x % planetSize;
            wrapped = true;
        }

        // Check Z axis
        if (z < 0) {
            newZ = planetSize + (z % planetSize);
            wrapped = true;
        } else if (z >= planetSize) {
            newZ = z % planetSize;
            wrapped = true;
        }

        if (wrapped) {
            // Pre-load chunks at destination to avoid black screen
            ChunkPos destChunk = new ChunkPos((int) Math.floor(newX / 16.0), (int) Math.floor(newZ / 16.0));
            ChunkLoadingHelper.forceLoadChunk(world, destChunk.x, destChunk.z);

            // Preserve velocity and rotation
            Vec3d velocity = player.getVelocity();
            float yaw = player.getYaw();
            float pitch = player.getPitch();

            player.teleport(world, newX, y, newZ, yaw, pitch);
            player.setVelocity(velocity);
        }
    }
}
