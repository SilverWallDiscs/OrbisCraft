package dev.silverwall.nocraftsky.mixin;

import dev.silverwall.nocraftsky.config.NoCraftsSkyConfig;
import dev.silverwall.nocraftsky.item.SpaceSuitItem;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin to handle oxygen consumption in space.
 */
@Mixin(PlayerEntity.class)
public abstract class PlayerEntityMixin {

    @Unique
    private int oxygenTicks = 0;

    @Inject(method = "tick", at = @At("TAIL"))
    private void handleOxygenInSpace(CallbackInfo ci) {
        PlayerEntity player = (PlayerEntity) (Object) this;
        NoCraftsSkyConfig config = NoCraftsSkyConfig.getInstance();

        if (player.getWorld().isClient) {
            return; // Only run on server
        }

        if (player.getY() >= config.spaceStartY) {
            // Check if player has a space suit
            if (SpaceSuitItem.hasSpaceSuit(player)) {
                // Space suit protects from oxygen loss
                if (player.getAir() < player.getMaxAir()) {
                    player.setAir(Math.min(player.getAir() + 2, player.getMaxAir()));
                }
                oxygenTicks = 0;
                return;
            }

            // Player is in space without suit — drain oxygen
            oxygenTicks++;

            if (oxygenTicks >= config.oxygenDrainRateTicks) {
                oxygenTicks = 0;

                // Reduce air (same as drowning mechanic)
                int air = player.getAir();
                if (air > 0) {
                    player.setAir(air - 1);
                } else {
                    // No air left — apply suffocation damage
                    player.damage(player.getDamageSources().drown(), 2.0f);
                }
            }
        } else {
            // Player is below space — restore oxygen
            if (player.getAir() < player.getMaxAir()) {
                player.setAir(Math.min(player.getAir() + 4, player.getMaxAir()));
            }
            oxygenTicks = 0;
        }
    }
}
