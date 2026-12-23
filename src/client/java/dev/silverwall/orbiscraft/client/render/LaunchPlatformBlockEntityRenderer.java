package dev.silverwall.orbiscraft.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.silverwall.orbiscraft.block.LaunchPlatformBlockEntity;
import dev.silverwall.orbiscraft.client.render.ShipReplicaClient;
import dev.silverwall.orbiscraft.registry.ModBlocks;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Draws a cyan anchor rail during normal construction and a red rail when
 * validation detects that the ship structure has connected to the world.
 */
public final class LaunchPlatformBlockEntityRenderer
        implements BlockEntityRenderer<LaunchPlatformBlockEntity, LaunchPlatformRenderState> {
    private static final int BORDER_COLOR = ARGB.colorFromFloat(0.68F, 0.30F, 0.84F, 1.0F);
    private static final int WORLD_CONNECTED_COLOR = ARGB.colorFromFloat(0.95F, 1.0F, 0.12F, 0.12F);
    private static final float RAIL_HEIGHT = 0.22F;
    private static final float RAIL_WIDTH = 0.055F;

    public LaunchPlatformBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    /**
     * The anchor stays at the launch site while the replica moves vertically.
     * Keep its render state globally visible so camera distance and frustum
     * culling cannot make the ship disappear during the orbital climb.
     */
    @Override
    public boolean shouldRenderOffScreen() {
        return ShipReplicaClient.hasActiveReplica();
    }

    @Override
    public int getViewDistance() {
        return ShipReplicaClient.hasActiveReplica() ? 4096 : 64;
    }

    @Override
    public boolean shouldRender(LaunchPlatformBlockEntity blockEntity, Vec3 cameraPosition) {
        return ShipReplicaClient.shouldRenderReplicaFrom(
                blockEntity.getBlockPos(),
                levelDimension(blockEntity)
        ) || BlockEntityRenderer.super.shouldRender(blockEntity, cameraPosition);
    }

    @Override
    public LaunchPlatformRenderState createRenderState() {
        return new LaunchPlatformRenderState();
    }

    @Override
    public void extractRenderState(
            LaunchPlatformBlockEntity blockEntity,
            LaunchPlatformRenderState state,
            float tickProgress,
            Vec3 cameraPosition,
            net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumblingOverlay
    ) {
        BlockEntityRenderer.super.extractRenderState(
                blockEntity, state, tickProgress, cameraPosition, crumblingOverlay
        );

        state.borderColor = blockEntity.isConnectedToWorld() ? WORLD_CONNECTED_COLOR : BORDER_COLOR;
        state.anchorPos = blockEntity.getBlockPos().immutable();
        state.dimension = levelDimension(blockEntity);

        Level level = blockEntity.getLevel();
        BlockPos pos = blockEntity.getBlockPos();
        if (level == null) {
            state.northEdge = true;
            state.eastEdge = true;
            state.southEdge = true;
            state.westEdge = true;
            return;
        }

        state.northEdge = !isPlatform(level, pos.relative(Direction.NORTH));
        state.eastEdge = !isPlatform(level, pos.relative(Direction.EAST));
        state.southEdge = !isPlatform(level, pos.relative(Direction.SOUTH));
        state.westEdge = !isPlatform(level, pos.relative(Direction.WEST));
    }

    @Override
    public void submit(
            LaunchPlatformRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState camera
    ) {
        ShipReplicaClient.submit(state.anchorPos, state.dimension, poseStack, collector, camera);

        if (!state.northEdge && !state.eastEdge && !state.southEdge && !state.westEdge) {
            return;
        }

        collector.submitCustomGeometry(poseStack, RenderTypes.debugFilledBox(), (pose, buffer) -> {
            if (state.northEdge) {
                box(buffer, pose, 0.0F, 1.0F - RAIL_HEIGHT, 0.0F,
                        1.0F, 1.0F, RAIL_WIDTH, state.borderColor);
            }
            if (state.eastEdge) {
                box(buffer, pose, 1.0F - RAIL_WIDTH, 1.0F - RAIL_HEIGHT, 0.0F,
                        1.0F, 1.0F, 1.0F, state.borderColor);
            }
            if (state.southEdge) {
                box(buffer, pose, 0.0F, 1.0F - RAIL_HEIGHT, 1.0F - RAIL_WIDTH,
                        1.0F, 1.0F, 1.0F, state.borderColor);
            }
            if (state.westEdge) {
                box(buffer, pose, 0.0F, 1.0F - RAIL_HEIGHT, 0.0F,
                        RAIL_WIDTH, 1.0F, 1.0F, state.borderColor);
            }
        });
    }

    private static String levelDimension(LaunchPlatformBlockEntity blockEntity) {
        Level level = blockEntity.getLevel();
        return level == null ? "" : level.dimension().identifier().toString();
    }

    private static boolean isPlatform(Level level, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getBlockState(pos).is(ModBlocks.LAUNCH_PLATFORM);
    }

    private static void box(
            VertexConsumer buffer,
            PoseStack.Pose pose,
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ,
            int color
    ) {
        quad(buffer, pose,
                minX, maxY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, minX, maxY, maxZ, color);
        quad(buffer, pose,
                minX, minY, maxZ, maxX, minY, maxZ, maxX, minY, minZ, minX, minY, minZ, color);
        quad(buffer, pose,
                minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ, maxX, minY, minZ, color);
        quad(buffer, pose,
                maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, minX, minY, maxZ, color);
        quad(buffer, pose,
                minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ, minX, minY, minZ, color);
        quad(buffer, pose,
                maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, maxX, minY, maxZ, color);
    }

    private static void quad(
            VertexConsumer buffer,
            PoseStack.Pose pose,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float x4, float y4, float z4,
            int color
    ) {
        buffer.addVertex(pose, x1, y1, z1).setColor(color);
        buffer.addVertex(pose, x2, y2, z2).setColor(color);
        buffer.addVertex(pose, x3, y3, z3).setColor(color);
        buffer.addVertex(pose, x4, y4, z4).setColor(color);
    }
}
