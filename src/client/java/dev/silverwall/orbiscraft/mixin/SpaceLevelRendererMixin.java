package dev.silverwall.orbiscraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.silverwall.orbiscraft.client.render.SpaceSkyboxRenderer;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mirrors Nuit's Minecraft 26.4 integration: prepare resources before the pass,
 * then replace the SkyRenderer call at the exact LevelRenderer sky-pass call site.
 */
@Mixin(value = LevelRenderer.class, priority = 900)
public abstract class SpaceLevelRendererMixin {
    @Inject(method = "addSkyPass", at = @At("HEAD"))
    private void orbiscraft$prepareBeforeSkyPass(
            FrameGraphBuilder frameGraph,
            GpuBufferSlice fogBuffer,
            CallbackInfo callback
    ) {
        Minecraft minecraft = Minecraft.getInstance();
        if (SpaceSkyboxRenderer.shouldRenderInCurrentLevel(minecraft)) {
            SpaceSkyboxRenderer.prepareBeforeSkyPass();
        }
    }

    @WrapOperation(
            method = {"lambda$addSkyPass$0", "lambda$addMainPass$0"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SkyRenderer;render(Lnet/minecraft/client/renderer/state/level/SkyRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;Lorg/joml/Vector4f;)V"
            ),
            require = 2
    )
    private void orbiscraft$renderSpaceSky(
            SkyRenderer skyRenderer,
            SkyRenderState skyState,
            RenderPass renderPass,
            Vector4f fogColor,
            Operation<Void> original
    ) {
        Minecraft minecraft = Minecraft.getInstance();
        float spaceOpacity = SpaceSkyboxRenderer.spaceSkyOpacity(minecraft);
        if (!SpaceSkyboxRenderer.shouldRenderInCurrentLevel(minecraft) || spaceOpacity <= 0.0F) {
            original.call(skyRenderer, skyState, renderPass, fogColor);
            return;
        }

        // During the altitude transition, draw the vanilla atmosphere first and
        // overlay the space sky at the matching alpha. At 100%, replace vanilla.
        boolean atmosphereAlreadyDrawn = spaceOpacity < 1.0F;
        if (atmosphereAlreadyDrawn) {
            original.call(skyRenderer, skyState, renderPass, fogColor);
        }

        Matrix4fStack skyModelViewStack = new Matrix4fStack(16);
        skyModelViewStack.set(RenderSystem.getModelViewStack());
        skyModelViewStack.setTranslation(0.0F, 0.0F, 0.0F);

        // If resources are unavailable, keep the vanilla sky instead of leaving a blank pass.
        if (!SpaceSkyboxRenderer.render(renderPass, skyModelViewStack, spaceOpacity)
                && !atmosphereAlreadyDrawn) {
            original.call(skyRenderer, skyState, renderPass, fogColor);
        }
    }
}
