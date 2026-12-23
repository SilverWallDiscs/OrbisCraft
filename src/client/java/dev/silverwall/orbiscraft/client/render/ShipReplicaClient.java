package dev.silverwall.orbiscraft.client.render;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.silverwall.orbiscraft.block.LaunchPlatformBlockEntity;
import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Submits the visual-only replica of a ship.
 *
 * Normal block models, block-entity renderers (chests, signs, banners, etc.)
 * and already-tracked source entities share the same group transform. No
 * duplicate block entities or entities are inserted into the client world.
 */
public final class ShipReplicaClient {
    private static volatile ShipReplicaPayload activeReplica;

    private ShipReplicaClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(ShipReplicaPayload.TYPE, (payload, context) ->
                Minecraft.getInstance().execute(() ->
                        activeReplica = payload.active() ? payload : null
                )
        );
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> activeReplica = null);
    }

    public static void submit(
            BlockPos anchor,
            String dimension,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState camera
    ) {
        ShipReplicaPayload replica = activeReplica;
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (replica == null
                || level == null
                || !replica.dimension().equals(dimension)
                || !replica.anchor().equals(anchor)
                || replica.blocks().isEmpty()) {
            return;
        }

        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (ShipReplicaPayload.BlockEntry block : replica.blocks()) {
            minY = Math.min(minY, block.relativePos().getY());
            maxY = Math.max(maxY, block.relativePos().getY());
        }

        // In 4.7.3 this shared transform becomes the animated ascent offset.
        double replicaLift = maxY - minY + 2.0;
        poseStack.pushPose();
        poseStack.translate(0.0, replicaLift, 0.0);

        // Submit ordinary baked block models.
        for (ShipReplicaPayload.BlockEntry block : replica.blocks()) {
            var model = minecraft.getModelManager()
                    .getBlockStateModelSet()
                    .get(block.state());
            List<BlockStateModelPart> parts = new ArrayList<>();
            model.collectParts(RandomSource.create(), parts);
            if (parts.isEmpty()) {
                continue;
            }

            poseStack.pushPose();
            poseStack.translate(
                    block.relativePos().getX(),
                    block.relativePos().getY(),
                    block.relativePos().getZ()
            );
            collector.submitBlockModel(
                    poseStack,
                    RenderTypes.solidMovingBlock(),
                    parts,
                    new int[] {-1},
                    0x00F000F0,
                    0,
                    0
            );
            poseStack.popPose();
        }

        // Reuse the source block entities' extracted render states at the
        // replica positions. Their inventories and live animation remain intact.
        var blockEntityDispatcher = minecraft.getBlockEntityRenderDispatcher();
        for (ShipReplicaPayload.BlockEntry block : replica.blocks()) {
            BlockPos sourcePos = replica.anchor().offset(block.relativePos());
            BlockEntity sourceBlockEntity = level.getBlockEntity(sourcePos);
            if (sourceBlockEntity == null || sourceBlockEntity.isRemoved()) {
                continue;
            }

            // The launch-platform renderer is the entry point that submits the
            // complete ship replica. Rendering it again from inside that same
            // replica would recursively submit the entire ship until stack overflow.
            // Its ordinary block model has already been submitted above.
            if (sourceBlockEntity instanceof LaunchPlatformBlockEntity) {
                continue;
            }

            var blockEntityRenderer = blockEntityDispatcher.getRenderer(sourceBlockEntity);
            if (blockEntityRenderer == null) {
                continue;
            }

            // The dispatcher requires this flag to exactly match the renderer's
            // own off-screen policy. Chests are not globally rendered; passing
            // true unconditionally causes tryExtractRenderState to discard them.
            boolean globallyRendered = blockEntityRenderer.shouldRenderOffScreen();
            BlockEntityRenderState renderState = blockEntityDispatcher.tryExtractRenderState(
                    sourceBlockEntity,
                    0.0F,
                    null,
                    globallyRendered
            );
            if (renderState == null) {
                continue;
            }

            poseStack.pushPose();
            poseStack.translate(
                    block.relativePos().getX(),
                    block.relativePos().getY(),
                    block.relativePos().getZ()
            );
            blockEntityDispatcher.submit(renderState, poseStack, collector, camera);
            poseStack.popPose();
        }

        // Render existing client-tracked ship entities as visual ghosts. The
        // source entities remain the only live instances in the world.
        var entityDispatcher = minecraft.getEntityRenderDispatcher();
        for (UUID entityId : replica.entities()) {
            Entity sourceEntity = level.getEntity(entityId);
            if (sourceEntity == null || sourceEntity.isRemoved()) {
                continue;
            }

            var renderState = entityDispatcher.extractEntity(sourceEntity, 0.0F);
            entityDispatcher.submit(
                    renderState,
                    camera,
                    sourceEntity.getX() - anchor.getX(),
                    sourceEntity.getY() - anchor.getY(),
                    sourceEntity.getZ() - anchor.getZ(),
                    poseStack,
                    collector
            );
        }

        poseStack.popPose();
    }
}
