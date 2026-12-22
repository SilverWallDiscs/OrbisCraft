package dev.silverwall.nocraftsky.mixin;

import dev.silverwall.nocraftsky.config.NoCraftsSkyConfig;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mixin to modify gravity and fall damage for entities in space.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    /**
     * Reduce gravity when entity is above spaceStartY.
     */
    @Inject(method = "getGravity", at = @At("RETURN"), cancellable = true)
    private void modifyGravity(CallbackInfoReturnable<Double> cir) {
        LivingEntity entity = (LivingEntity) (Object) this;
        NoCraftsSkyConfig config = NoCraftsSkyConfig.getInstance();

        if (entity.getY() >= config.spaceStartY) {
            // Apply reduced gravity in space
            double originalGravity = cir.getReturnValue();
            double spaceGravity = originalGravity * config.spaceGravityMultiplier;
            cir.setReturnValue(spaceGravity);
        }
    }

    /**
     * Cancel fall damage when in space.
     */
    @Inject(method = "handleFallDamage", at = @At("HEAD"), cancellable = true)
    private void cancelFallDamageInSpace(float fallDistance, float damageMultiplier, DamageSource damageSource, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity entity = (LivingEntity) (Object) this;
        NoCraftsSkyConfig config = NoCraftsSkyConfig.getInstance();

        if (entity.getY() >= config.spaceStartY) {
            // No fall damage in space
            cir.setReturnValue(false);
        }
    }
}
