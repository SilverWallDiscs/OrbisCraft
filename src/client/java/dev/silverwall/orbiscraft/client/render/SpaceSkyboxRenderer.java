package dev.silverwall.orbiscraft.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Optional;

public final class SpaceSkyboxRenderer {
    private static final float RADIUS = 96.0F;
    private static final Vector4f WHITE = new Vector4f(1.0F, 1.0F, 1.0F, 1.0F);
    private static final Vector3f ZERO = new Vector3f();
    private static final Matrix4f IDENTITY_TEXTURE = new Matrix4f();

    /*
     * This pipeline is intentionally independent from world/entity pipelines:
     * it has a texture sampler and projection transforms only, no fog or
     * directional-light bind groups, and no depth attachment/test/write.
     */
    private static final RenderPipeline SKYBOX_PIPELINE = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "pipeline/space_skybox"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withFragmentShader("core/position_tex_color")
            .withCull(false)
            .withVertexShader("core/position_tex_color")
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withDepthStencilState(Optional.empty())
            .build();

    private static final Identifier[] FACES = {
            texture("north"), texture("south"), texture("east"),
            texture("west"), texture("up"), texture("down")
    };

    private static final StagedVertexBuffer STAGED_BUFFER =
            new StagedVertexBuffer(() -> OrbisCraft.MOD_ID + " space skybox", RenderType.SMALL_BUFFER_SIZE);

    private SpaceSkyboxRenderer() {
    }

    public static void render(RenderPass renderPass) {
        StagedVertexBuffer.Draw[] draws = new StagedVertexBuffer.Draw[FACES.length];

        for (int face = 0; face < FACES.length; face++) {
            StagedVertexBuffer.Draw draw = STAGED_BUFFER.appendDraw(
                    DefaultVertexFormat.POSITION_TEX_COLOR,
                    PrimitiveTopology.QUADS
            );
            draws[face] = draw;
            writeFace(STAGED_BUFFER.getVertexBuilder(draw), face);
        }

        STAGED_BUFFER.upload();

        renderPass.setPipeline(RenderSystem.getCompiledPipeline(SKYBOX_PIPELINE, renderPass.activeSubpass()));
        RenderSystem.bindDefaultUniforms(renderPass);
        renderPass.setUniform(
                "DynamicTransforms",
                RenderSystem.getDynamicUniforms().writeTransform(
                        RenderSystem.getModelViewMatrixCopy(),
                        WHITE,
                        ZERO,
                        IDENTITY_TEXTURE
                )
        );

        Minecraft minecraft = Minecraft.getInstance();
        for (int face = 0; face < draws.length; face++) {
            StagedVertexBuffer.ExecuteInfo info = STAGED_BUFFER.getExecuteInfo(draws[face]);
            if (info == null) {
                continue;
            }

            var texture = minecraft.getTextureManager().getTexture(FACES[face]);
            renderPass.setUniform("Sampler0", texture.textureView(), texture.sampler());
            renderPass.setVertexBuffer(0, info.vertexBuffer().slice());
            renderPass.setIndexBuffer(info.indexBuffer(), info.indexType());
            renderPass.drawIndexed(info.indexCount(), 1, info.firstIndex(), info.baseVertex(), 0);
        }

        STAGED_BUFFER.endFrame();
    }

    private static void writeFace(VertexConsumer buffer, int face) {
        switch (face) {
            case 0 -> face(buffer,
                    -RADIUS, -RADIUS, -RADIUS, RADIUS, -RADIUS, -RADIUS,
                    RADIUS, RADIUS, -RADIUS, -RADIUS, RADIUS, -RADIUS);
            case 1 -> face(buffer,
                    RADIUS, -RADIUS, RADIUS, -RADIUS, -RADIUS, RADIUS,
                    -RADIUS, RADIUS, RADIUS, RADIUS, RADIUS, RADIUS);
            case 2 -> face(buffer,
                    RADIUS, -RADIUS, -RADIUS, RADIUS, -RADIUS, RADIUS,
                    RADIUS, RADIUS, RADIUS, RADIUS, RADIUS, -RADIUS);
            case 3 -> face(buffer,
                    -RADIUS, -RADIUS, RADIUS, -RADIUS, -RADIUS, -RADIUS,
                    -RADIUS, RADIUS, -RADIUS, -RADIUS, RADIUS, RADIUS);
            case 4 -> face(buffer,
                    -RADIUS, RADIUS, -RADIUS, RADIUS, RADIUS, -RADIUS,
                    RADIUS, RADIUS, RADIUS, -RADIUS, RADIUS, RADIUS);
            case 5 -> face(buffer,
                    -RADIUS, -RADIUS, RADIUS, RADIUS, -RADIUS, RADIUS,
                    RADIUS, -RADIUS, -RADIUS, -RADIUS, -RADIUS, -RADIUS);
            default -> throw new IllegalArgumentException("Unknown skybox face: " + face);
        }
    }

    private static void face(
            VertexConsumer buffer,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float x4, float y4, float z4
    ) {
        vertex(buffer, x1, y1, z1, 0.0F, 1.0F);
        vertex(buffer, x2, y2, z2, 1.0F, 1.0F);
        vertex(buffer, x3, y3, z3, 1.0F, 0.0F);
        vertex(buffer, x4, y4, z4, 0.0F, 0.0F);
    }

    private static void vertex(VertexConsumer buffer, float x, float y, float z, float u, float v) {
        buffer.addVertex(x, y, z).setUv(u, v).setColor(0xFFFFFFFF);
    }

    private static Identifier texture(String face) {
        return Identifier.fromNamespaceAndPath(
                OrbisCraft.MOD_ID,
                "textures/environment/sky/space/" + face + ".png"
        );
    }
}
