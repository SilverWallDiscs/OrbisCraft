package dev.silverwall.orbiscraft.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.textures.TextureWithSampler;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import java.util.Optional;

public final class SpaceSkyboxRenderer {
    private static final float RADIUS = 96.0F;
    private static final Vector4f WHITE = new Vector4f(1.0F, 1.0F, 1.0F, 1.0F);
    private static final Vector3f ZERO = new Vector3f();
    private static final Matrix4f IDENTITY_TEXTURE = new Matrix4f();

    /*
     * Projection-only textured pipeline: deliberately does not inherit the
     * fog or lighting snippets used by world/entity render types.
     */
    private static final RenderPipeline SKYBOX_PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "pipeline/space_skybox"))
                    .withVertexShader("core/position_tex_color")
                    .withFragmentShader("core/position_tex_color")
                    .withSampler("Sampler0")
                    .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
                    .withDepthWrite(false)
                    .withCull(false)
                    .withVertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS)
                    .build()
    );

    private static final Identifier[] FACES = {
            texture("north"), texture("south"), texture("east"),
            texture("west"), texture("up"), texture("down")
    };

    private static final ByteBufferBuilder ALLOCATOR = new ByteBufferBuilder(RenderType.SMALL_BUFFER_SIZE);
    private static MappableRingBuffer vertexBuffer;
    private static GpuBuffer indexBuffer;
    private static VertexFormat.IndexType indexType;
    private static boolean geometryReady;

    private SpaceSkyboxRenderer() {
    }

    public static void render(RenderPass renderPass) {
        ensureGeometry();

        renderPass.setPipeline(RenderSystem.getCompiledPipeline(SKYBOX_PIPELINE, renderPass.activeSubpass()));
        RenderSystem.bindDefaultUniforms(renderPass);
        renderPass.setUniform(
                "DynamicTransforms",
                RenderSystem.getDynamicUniforms().writeTransform(
                        RenderSystem.getModelViewMatrix(),
                        WHITE,
                        ZERO,
                        IDENTITY_TEXTURE
                )
        );
        renderPass.setVertexBuffer(0, vertexBuffer.currentBuffer());
        renderPass.setIndexBuffer(indexBuffer, indexType);

        Minecraft minecraft = Minecraft.getInstance();
        for (int face = 0; face < FACES.length; face++) {
            TextureWithSampler texture = minecraft.getTextureManager().getTexture(FACES[face]);
            renderPass.setUniform("Sampler0", texture.textureView(), texture.sampler());
            renderPass.drawIndexed(6, 1, face * 6, face * 4, 0);
        }

        vertexBuffer.rotate();
    }

    private static void ensureGeometry() {
        if (geometryReady) {
            return;
        }

        BufferBuilder builder = new BufferBuilder(
                ALLOCATOR,
                VertexFormat.Mode.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

        // Keep the original face order and UV mapping from the previous renderer.
        face(builder,
                -RADIUS, -RADIUS, -RADIUS,  RADIUS, -RADIUS, -RADIUS,
                 RADIUS,  RADIUS, -RADIUS, -RADIUS,  RADIUS, -RADIUS);
        face(builder,
                 RADIUS, -RADIUS,  RADIUS, -RADIUS, -RADIUS,  RADIUS,
                -RADIUS,  RADIUS,  RADIUS,  RADIUS,  RADIUS,  RADIUS);
        face(builder,
                 RADIUS, -RADIUS, -RADIUS,  RADIUS, -RADIUS,  RADIUS,
                 RADIUS,  RADIUS,  RADIUS,  RADIUS,  RADIUS, -RADIUS);
        face(builder,
                -RADIUS, -RADIUS,  RADIUS, -RADIUS, -RADIUS, -RADIUS,
                -RADIUS,  RADIUS, -RADIUS, -RADIUS,  RADIUS,  RADIUS);
        face(builder,
                -RADIUS,  RADIUS, -RADIUS,  RADIUS,  RADIUS, -RADIUS,
                 RADIUS,  RADIUS,  RADIUS, -RADIUS,  RADIUS,  RADIUS);
        face(builder,
                -RADIUS, -RADIUS,  RADIUS,  RADIUS, -RADIUS,  RADIUS,
                 RADIUS, -RADIUS, -RADIUS, -RADIUS, -RADIUS, -RADIUS);

        try (MeshData mesh = builder.buildOrThrow()) {
            MeshData.DrawState drawState = mesh.drawState();
            int vertexBytes = drawState.vertexCount() * drawState.format().getVertexSize();
            vertexBuffer = new MappableRingBuffer(
                    () -> OrbisCraft.MOD_ID + " space skybox vertices",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_MAP_WRITE,
                    vertexBytes
            );

            try (GpuBuffer.MappedView mapped = RenderSystem.getDevice()
                    .createCommandEncoder()
                    .mapBuffer(vertexBuffer.currentBuffer().slice(0, mesh.vertexBuffer().remaining()), false, true)) {
                MemoryUtil.memCopy(mesh.vertexBuffer(), mapped.data());
            }

            indexBuffer = SKYBOX_PIPELINE.getVertexFormat().uploadImmediateIndexBuffer(mesh.indexBuffer());
            indexType = drawState.indexType();
        }

        geometryReady = true;
    }

    private static void face(
            BufferBuilder builder,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float x4, float y4, float z4
    ) {
        vertex(builder, x1, y1, z1, 0.0F, 1.0F);
        vertex(builder, x2, y2, z2, 1.0F, 1.0F);
        vertex(builder, x3, y3, z3, 1.0F, 0.0F);
        vertex(builder, x4, y4, z4, 0.0F, 0.0F);
    }

    private static void vertex(BufferBuilder builder, float x, float y, float z, float u, float v) {
        builder.addVertex(x, y, z).setUv(u, v).setColor(0xFFFFFFFF);
    }

    private static Identifier texture(String face) {
        return Identifier.fromNamespaceAndPath(
                OrbisCraft.MOD_ID,
                "textures/environment/sky/space/" + face + ".png"
        );
    }
}
