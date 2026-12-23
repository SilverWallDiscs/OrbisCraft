package dev.silverwall.orbiscraft.mixin;

import dev.silverwall.orbiscraft.client.ShipTravelClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces only the visual output of vanilla's dimension loading screen while
 * OrbisCraft is materializing a ship. The original screen still ticks and
 * closes from LevelLoadTracker.isLevelReady(), so chunk loading is untouched.
 */
@Mixin(LevelLoadingScreen.class)
public abstract class ShipTravelLoadingScreenMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void orbiscraft$renderShipTravelLoadingScreen(
            GuiGraphicsExtractor graphics,
            CallbackInfo callback
    ) {
        if (!ShipTravelClient.shouldOverrideVanillaLoadingScreen()) {
            return;
        }

        ShipTravelClient.renderVanillaLoadingScreen(graphics);
        callback.cancel();
    }
}
