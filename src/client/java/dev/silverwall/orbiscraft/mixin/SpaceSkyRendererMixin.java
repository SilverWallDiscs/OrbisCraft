package dev.silverwall.orbiscraft.mixin;

import com.mojang.blaze3d.systems.RenderPass;
import dev.silverwall.orbiscraft.client.render.SpaceSkyboxRenderer;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRenderer.class)
public abstract class SpaceSkyRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void orbiscraft$renderSpaceSky(RenderPass renderPass, CallbackInfo callback) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.level.dimension().equals(ModDimensions.SPACE)) {
            return;
        }

        SpaceSkyboxRenderer.render(renderPass);
        callback.cancel();
    }
}
