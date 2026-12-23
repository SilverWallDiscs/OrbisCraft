package dev.silverwall.orbiscraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.silverwall.orbiscraft.client.render.ShipReplicaClient;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hides the source ship's tracked entities and block-entity render states while
 * their visual copies move together in the ascent replica.
 */
@Mixin(LevelExtractor.class)
public abstract class ShipLevelExtractorMixin {
    @Inject(method = "isEntityVisible", at = @At("HEAD"), cancellable = true)
    private void orbiscraft$hideSourceShipEntities(
            Entity entity,
            Frustum frustum,
            double cameraX,
            double cameraY,
            double cameraZ,
            float partialTicks,
            long chunkFadeDuration,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (ShipReplicaClient.shouldHideSourceEntity(entity)) {
            callback.setReturnValue(false);
        }
    }

    @WrapOperation(
            method = "extractVisibleBlockEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;Z)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;"
            )
    )
    private BlockEntityRenderState orbiscraft$hideSourceShipBlockEntities(
            BlockEntityRenderDispatcher dispatcher,
            BlockEntity blockEntity,
            float partialTick,
            ModelFeatureRenderer.CrumblingOverlay overlay,
            boolean globallyRendered,
            Operation<BlockEntityRenderState> original
    ) {
        if (ShipReplicaClient.shouldHideSourceBlockEntity(blockEntity)) {
            return null;
        }
        return original.call(dispatcher, blockEntity, partialTick, overlay, globallyRendered);
    }
}
