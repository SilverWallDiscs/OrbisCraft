package dev.silverwall.orbiscraft.mixin;

import dev.silverwall.orbiscraft.block.ShipCollisionManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps captured entities still so they cannot fall or lose their support. */
@Mixin(ClientLevel.class)
public abstract class ShipClientFreezeMixin {
    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void orbiscraft$freezeShipEntities(Entity entity, CallbackInfo callback) {
        if (ShipCollisionManager.isFrozen(entity)) {
            callback.cancel();
        }
    }
}
