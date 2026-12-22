package dev.silverwall.orbiscraft.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;

/**
 * Draws a camera-centered cubemap from OrbisCraft's six supplied space-sky
 * textures. The cube stays close enough to the camera to avoid being clipped
 * or completely washed out by the biome fog at short render distances.
 */
public final class SpaceSkyboxRenderer {
    private static final int FULL_BRIGHT = 0x00F000F0;
    private static final float MINIMUM_RADIUS = 12.0F;
    private static final float MAXIMUM_RADIUS = 48.0F;
    private static final float FAR_PLANE_RADIUS_FACTOR = 0.20F;

    private static final Identifier NORTH = texture("north");
    private static final Identifier SOUTH = texture("south");
    private static final Identifier EAST = texture("east");
    private static final Identifier WEST = texture("west");
    private static final Identifier UP = texture("up");
    private static final Identifier DOWN = texture("down");

    private SpaceSkyboxRenderer() {
    }

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(SpaceSkyboxRenderer::collectSubmits);
    }

    private static void collectSubmits(LevelSubmitContext context) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.level.dimension().equals(ModDimensions.SPACE)) {
            return;
        }

        CameraRenderState camera = context.levelState().cameraRenderState;
        if (camera == null || !camera.initialized) {
            return;
        }

        // The submit pose is camera-relative. Keep the cube well inside the
        // far plane and fog range even when the player uses a short view distance.
        float radius = Math.max(
                MINIMUM_RADIUS,
                Math.min(MAXIMUM_RADIUS, camera.depthFar * FAR_PLANE_RADIUS_FACTOR)
        );
        PoseStack poseStack = context.poseStack();

        submitFace(context, poseStack, NORTH,
                -radius, -radius, -radius,
                 radius, -radius, -radius,
                 radius,  radius, -radius,
                -radius,  radius, -radius,
                0.0F, 0.0F, 1.0F);

        submitFace(context, poseStack, SOUTH,
                 radius, -radius, radius,
                -radius, -radius, radius,
                -radius,  radius, radius,
                 radius,  radius, radius,
                0.0F, 0.0F, -1.0F);

        submitFace(context, poseStack, EAST,
                 radius, -radius, -radius,
                 radius, -radius,  radius,
                 radius,  radius,  radius,
                 radius,  radius, -radius,
                -1.0F, 0.0F, 0.0F);

        submitFace(context, poseStack, WEST,
                -radius, -radius,  radius,
                -radius, -radius, -radius,
                -radius,  radius, -radius,
                -radius,  radius,  radius,
                 1.0F, 0.0F, 0.0F);

        submitFace(context, poseStack, UP,
                -radius, radius, -radius,
                 radius, radius, -radius,
                 radius, radius,  radius,
                -radius, radius,  radius,
                0.0F, -1.0F, 0.0F);

        submitFace(context, poseStack, DOWN,
                -radius, -radius,  radius,
                 radius, -radius,  radius,
                 radius, -radius, -radius,
                -radius, -radius, -radius,
                0.0F, 1.0F, 0.0F);
    }

    private static void submitFace(
            LevelSubmitContext context,
            PoseStack poseStack,
            Identifier texture,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float x4, float y4, float z4,
            float normalX, float normalY, float normalZ
    ) {
        context.submitNodeCollector().submitCustomGeometry(
                poseStack,
                RenderTypes.entityCutout(texture),
                (pose, buffer) -> {
                    vertex(buffer, pose, x1, y1, z1, 0.0F, 1.0F, normalX, normalY, normalZ);
                    vertex(buffer, pose, x2, y2, z2, 1.0F, 1.0F, normalX, normalY, normalZ);
                    vertex(buffer, pose, x3, y3, z3, 1.0F, 0.0F, normalX, normalY, normalZ);
                    vertex(buffer, pose, x4, y4, z4, 0.0F, 0.0F, normalX, normalY, normalZ);
                }
        );
    }

    private static void vertex(
            VertexConsumer buffer,
            PoseStack.Pose pose,
            float x, float y, float z,
            float u, float v,
            float normalX, float normalY, float normalZ
    ) {
        buffer.addVertex(pose, x, y, z)
                .setColor(0xFFFFFFFF)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(FULL_BRIGHT)
                .setNormal(pose, normalX, normalY, normalZ);
    }

    private static Identifier texture(String face) {
        return Identifier.fromNamespaceAndPath(
                OrbisCraft.MOD_ID,
                "textures/environment/sky/space/" + face + ".png"
        );
    }
}
