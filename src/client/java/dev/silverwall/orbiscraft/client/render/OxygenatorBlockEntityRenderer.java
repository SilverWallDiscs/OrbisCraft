package dev.silverwall.orbiscraft.client.render;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

import dev.silverwall.orbiscraft.block.OxygenatorBlockEntity;
import dev.silverwall.orbiscraft.block.RoomScanner;

/**
 * Draws a translucent voxel surface that expands from the oxygenator following
 * the room scan order. Internal faces are omitted, leaving a continuous shell.
 */
public final class OxygenatorBlockEntityRenderer implements BlockEntityRenderer<OxygenatorBlockEntity, OxygenatorRenderState> {
    private static final int BUBBLE_COLOR = ARGB.colorFromFloat(0.24f, 0.16f, 0.78f, 1.0f);

    public OxygenatorBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public OxygenatorRenderState createRenderState() {
        return new OxygenatorRenderState();
    }

    @Override
    public void extractRenderState(
            OxygenatorBlockEntity blockEntity,
            OxygenatorRenderState state,
            float tickProgress,
            Vec3 cameraPosition,
            net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumblingOverlay
    ) {
        BlockEntityRenderer.super.extractRenderState(blockEntity, state, tickProgress, cameraPosition, crumblingOverlay);

        state.roomSealed = blockEntity.isRoomSealed();
        state.canProduceOxygen = blockEntity.canProduceOxygen();
        state.fillPercentage = blockEntity.getOxygenPercentage();

        RoomScanner.Result scan = blockEntity.getClientRenderScan();
        if (scan != null && scan.sealed()) {
            state.roomCells = scan.interiorPositions();
        } else {
            state.roomCells = List.of();
        }

        if (!state.roomSealed) {
            state.label = Component.translatable("gui.orbiscraft.oxygen_leaking").getString();
        } else if (!state.canProduceOxygen) {
            state.label = Component.translatable("gui.orbiscraft.oxygen_no_vegetation").getString();
        } else {
            state.label = Component.translatable("gui.orbiscraft.oxygen_percentage", state.fillPercentage).getString();
        }
    }

    @Override
    public void submit(
            OxygenatorRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState camera
    ) {
        if (state.roomSealed && state.canProduceOxygen && state.fillPercentage > 0 && !state.roomCells.isEmpty()) {
            int filledCellCount = Math.max(
                    1,
                    Math.min(
                            state.roomCells.size(),
                            (int) Math.ceil(state.roomCells.size() * state.fillPercentage / 100.0)
                    )
            );

            List<BlockPos> filledCells = state.roomCells.subList(0, filledCellCount);
            Set<Long> filled = new HashSet<>(filledCellCount * 2);
            for (BlockPos worldPos : filledCells) {
                filled.add(localPosition(state.blockPos, worldPos).asLong());
            }

            collector.submitCustomGeometry(poseStack, RenderTypes.debugFilledBox(), (pose, buffer) -> {
                for (BlockPos worldPos : filledCells) {
                    BlockPos local = localPosition(state.blockPos, worldPos);
                    submitExposedFaces(pose, buffer, local, filled);
                }
            });
        }

        if (!state.label.isEmpty()) {
            collector.submitNameTag(
                    poseStack,
                    new Vec3(0.5, 1.25, 0.5),
                    0,
                    Component.literal(state.label),
                    true,
                    state.lightCoords,
                    camera
            );
        }
    }

    private static BlockPos localPosition(BlockPos origin, BlockPos worldPos) {
        return new BlockPos(
                worldPos.getX() - origin.getX(),
                worldPos.getY() - origin.getY(),
                worldPos.getZ() - origin.getZ()
        );
    }

    private static void submitExposedFaces(
            PoseStack.Pose pose,
            VertexConsumer buffer,
            BlockPos cell,
            Set<Long> filled
    ) {
        int x = cell.getX();
        int y = cell.getY();
        int z = cell.getZ();

        float minX = x + 0.006f;
        float minY = y + 0.006f;
        float minZ = z + 0.006f;
        float maxX = x + 0.994f;
        float maxY = y + 0.994f;
        float maxZ = z + 0.994f;

        if (!contains(filled, x, y - 1, z)) {
            quad(buffer, pose, minX, minY, maxZ, maxX, minY, maxZ, maxX, minY, minZ, minX, minY, minZ);
        }
        if (!contains(filled, x, y + 1, z)) {
            quad(buffer, pose, minX, maxY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, minX, maxY, maxZ);
        }
        if (!contains(filled, x, y, z - 1)) {
            quad(buffer, pose, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ, maxX, minY, minZ);
        }
        if (!contains(filled, x, y, z + 1)) {
            quad(buffer, pose, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, minX, minY, maxZ);
        }
        if (!contains(filled, x - 1, y, z)) {
            quad(buffer, pose, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ, minX, minY, minZ);
        }
        if (!contains(filled, x + 1, y, z)) {
            quad(buffer, pose, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, maxX, minY, maxZ);
        }
    }

    private static boolean contains(Set<Long> filled, int x, int y, int z) {
        return filled.contains(new BlockPos(x, y, z).asLong());
    }

    private static void quad(
            VertexConsumer buffer,
            PoseStack.Pose pose,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float x4, float y4, float z4
    ) {
        buffer.addVertex(pose, x1, y1, z1).setColor(BUBBLE_COLOR);
        buffer.addVertex(pose, x2, y2, z2).setColor(BUBBLE_COLOR);
        buffer.addVertex(pose, x3, y3, z3).setColor(BUBBLE_COLOR);
        buffer.addVertex(pose, x4, y4, z4).setColor(BUBBLE_COLOR);
    }
}
