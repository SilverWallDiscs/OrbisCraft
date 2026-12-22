package dev.silverwall.orbiscraft.mixin;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import dev.silverwall.orbiscraft.client.render.SpaceSkyboxRenderer;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Provides a guaranteed pre-sky-pass preparation point. Fabric's COLLECT_SUBMITS
 * event runs after the sky has already been drawn, so it is too late for uploads.
 */
@Mixin(LevelRenderer.class)
public abstract class SpaceLevelRendererMixin {
    @Inject(method = "addSkyPass", at = @At("HEAD"))
    private void orbiscraft$prepareBeforeSkyPass(
            FrameGraphBuilder frameGraph,
            GpuBufferSlice fogBuffer,
            CallbackInfo callback
    ) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null && minecraft.level.dimension().equals(ModDimensions.SPACE)) {
            SpaceSkyboxRenderer.prepareBeforeSkyPass();
        }
    }
}
