package dev.silverwall.orbiscraft.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import dev.silverwall.orbiscraft.client.render.SpaceSkyboxRenderer;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRenderer.class)
public abstract class SpaceSkyRendererMixin {
    @Inject(method = "prepare", at = @At("HEAD"))
    private void orbiscraft$trackVanillaPrepare(SkyRenderState skyState, CallbackInfo callback) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null && minecraft.level.dimension().equals(ModDimensions.SPACE)) {
            SpaceSkyboxRenderer.markVanillaPrepareReached();
        }
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void orbiscraft$renderSpaceSky(
            SkyRenderState skyState,
            RenderPass renderPass,
            Vector4f fogColor,
            CallbackInfo callback
    ) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.level.dimension().equals(ModDimensions.SPACE)) {
            return;
        }

        // Never blank the vanilla sky unless every custom resource is drawable.
        if (SpaceSkyboxRenderer.render(renderPass)) {
            callback.cancel();
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void orbiscraft$releaseSpaceSky(CallbackInfo callback) {
        SpaceSkyboxRenderer.close();
    }
}
