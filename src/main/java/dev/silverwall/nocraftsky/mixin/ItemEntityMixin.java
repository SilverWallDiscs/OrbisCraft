package dev.silverwall.nocraftsky.mixin;

import dev.silverwall.nocraftsky.config.NoCraftsSkyConfig;
import net.minecraft.entity.ItemEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin to make dropped items float in space instead of falling.
 */
@Mixin(ItemEntity.class)
public abstract class ItemEntityMixin {

    @Inject(method = "tick", at = @At("HEAD"))
    private void floatInSpace(CallbackInfo ci) {
        ItemEntity item = (ItemEntity) (Object) this;
        NoCraftsSkyConfig config = NoCraftsSkyConfig.getInstance();

        if (item.getY() >= config.spaceStartY && !item.isOnGround()) {
            // Items float slowly upward in space
            Vec3d velocity = item.getVelocity();
            
            // Cancel downward velocity and add slight upward drift
            if (velocity.y < 0) {
                item.setVelocity(velocity.x * 0.95, 0.02, velocity.z * 0.95);
            }
        }
    }
}
