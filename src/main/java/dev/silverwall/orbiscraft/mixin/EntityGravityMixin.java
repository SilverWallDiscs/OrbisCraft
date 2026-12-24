package dev.silverwall.orbiscraft.mixin;

import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Applies reduced gravity to players while they are in OrbisCraft Space. */
@Mixin(Entity.class)
public abstract class EntityGravityMixin {
    @Inject(method = "getDefaultGravity", at = @At("RETURN"), cancellable = true)
    private void orbiscraft$spacePlayerGravity(CallbackInfoReturnable<Double> callback) {
        Entity entity = (Entity) (Object) this;
        if (entity instanceof Player
                && entity.level().dimension().equals(ModDimensions.SPACE)) {
            callback.setReturnValue(0.004D);
        }
    }
}
