package dev.silverwall.orbiscraft.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Optional;

public final class SpaceSkyboxRenderer {
    private static final float RADIUS = 96.0F;
    private static final int FACE_COUNT = 6;
    private static final int VERTICES_PER_FACE = 4;
    private static final int INDICES_PER_FACE = 6;
    private static final int TOTAL_INDEX_COUNT = FACE_COUNT * INDICES_PER_FACE;
    private static final String[] FACE_NAMES = {"north", "south", "east", "west", "up", "down"};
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
    private static final TextureHandle[] TEXTURES = new TextureHandle[FACE_COUNT];

    // Immutable geometry is allocated/uploaded once, before the first sky pass.
    private static GpuBuffer vertexBuffer;
    // Minecraft's shared index buffer is requested again for every pre-sky prepare.
    private static GpuBuffer indexBuffer;
    private static IndexType indexType;
    private static GpuBufferSlice dynamicTransforms;

    // One-time diagnostics for the next in-game log.
    private static boolean vanillaPrepareObserved;
    private static boolean vanillaPrepareLogWritten;
    private static boolean prepareLogWritten;
    private static boolean renderLogWritten;

    private SpaceSkyboxRenderer() {
    }

    /**
     * Records whether vanilla reaches SkyRenderer.prepare(). Actual preparation
     * is performed from LevelRenderer.addSkyPass, a reliable pre-pass hook.
     */
    public static void markVanillaPrepareReached() {
        vanillaPrepareObserved = true;
        if (!vanillaPrepareLogWritten) {
            vanillaPrepareLogWritten = true;
            OrbisCraft.LOGGER.info(
                    "[SpaceSkybox] SkyRenderer.prepare() was invoked for the current client session."
            );
        }
    }

    /**
     * Called at the head of LevelRenderer.addSkyPass, before the sky RenderPass
     * is opened. Builds the static mesh once, requests the shared quad-index
     * buffer each frame, resolves all texture handles, and prepares this frame's
     * sky model-view transform while no RenderPass is active.
     */
    public static void prepareBeforeSkyPass() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.level.dimension().equals(ModDimensions.SPACE)) {
            return;
        }

        if (vertexBuffer == null) {
            vertexBuffer = buildVertexBuffer();
        }

        RenderSystem.AutoStorageIndexBuffer indices =
                RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        indexBuffer = indices.getBuffer(TOTAL_INDEX_COUNT);
        indexType = indices.type();

        // TextureManager.getTexture can create/upload on first lookup. Resolve all six pre-pass.
        for (int face = 0; face < FACE_COUNT; face++) {
            TEXTURES[face] = minecraft.getTextureManager().getTexture(FACES[face]);
        }

        // addSkyPass runs while the renderer has the current sky view matrix set up.
        Matrix4f skyModelView = RenderSystem.getModelViewMatrixCopy();
        dynamicTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                skyModelView,
                WHITE,
                ZERO,
                IDENTITY_TEXTURE
        );

        if (!prepareLogWritten) {
            prepareLogWritten = true;
            OrbisCraft.LOGGER.info(
                    "[SpaceSkybox] prepareBeforeSkyPass() ran. vanilla SkyRenderer.prepare observed={}, " +
                            "vertexBuffer={}, indexBuffer={}, indexType={}, dynamicTransforms={}, textures={}/{}, skyModelView={}",
                    vanillaPrepareObserved,
                    vertexBuffer != null,
                    indexBuffer != null,
                    indexType != null,
                    dynamicTransforms != null,
                    countLoadedTextures(),
                    FACE_COUNT,
                    skyModelView
            );
        }
    }

    /**
     * Draw-only stage. Returns true only when every resource needed for all six
     * faces is ready; the mixin must leave vanilla sky rendering intact otherwise.
     */
    public static boolean render(RenderPass renderPass) {
        String missing = describeMissingResources();
        if (!renderLogWritten) {
            renderLogWritten = true;
            OrbisCraft.LOGGER.info(
                    "[SpaceSkybox] render() reached. vanilla SkyRenderer.prepare observed={}, missing={}",
                    vanillaPrepareObserved,
                    missing.isEmpty() ? "none" : missing
            );
        }

        if (!missing.isEmpty()) {
            return false;
        }

        renderPass.setPipeline(RenderSystem.getCompiledPipeline(SKYBOX_PIPELINE, renderPass.activeSubpass()));
        RenderSystem.bindDefaultUniforms(renderPass);
        renderPass.setUniform("DynamicTransforms", dynamicTransforms);
        renderPass.setVertexBuffer(0, vertexBuffer.slice());
        renderPass.setIndexBuffer(indexBuffer, indexType);

        for (int face = 0; face < FACE_COUNT; face++) {
            TextureHandle texture = TEXTURES[face];
            renderPass.setUniform("Sampler0", texture.textureView(), texture.sampler());
            renderPass.drawIndexed(INDICES_PER_FACE, 1, face * INDICES_PER_FACE, 0, 0);
        }

        return true;
    }

    /**
     * Releases the owned static vertex buffer when Minecraft disposes SkyRenderer.
     * The index buffer is RenderSystem's shared sequential-quad buffer and is not owned here.
     */
    public static void close() {
        if (vertexBuffer != null) {
            vertexBuffer.close();
            vertexBuffer = null;
        }

        indexBuffer = null;
        indexType = null;
        dynamicTransforms = null;

        for (int face = 0; face < TEXTURES.length; face++) {
            TEXTURES[face] = null;
        }
    }

    private static String describeMissingResources() {
        StringBuilder missing = new StringBuilder();
        appendMissing(missing, vertexBuffer == null, "vertexBuffer");
        appendMissing(missing, indexBuffer == null, "indexBuffer");
        appendMissing(missing, indexType == null, "indexType");
        appendMissing(missing, dynamicTransforms == null, "dynamicTransforms");

        for (int face = 0; face < FACE_COUNT; face++) {
            appendMissing(missing, TEXTURES[face] == null, "texture[" + FACE_NAMES[face] + "]");
        }

        return missing.toString();
    }

    private static void appendMissing(StringBuilder missing, boolean isMissing, String name) {
        if (!isMissing) {
            return;
        }

        if (missing.length() > 0) {
            missing.append(", ");
        }
        missing.append(name);
    }

    private static int countLoadedTextures() {
        int loaded = 0;
        for (TextureHandle texture : TEXTURES) {
            if (texture != null) {
                loaded++;
            }
        }
        return loaded;
    }

    private static GpuBuffer buildVertexBuffer() {
        int vertexSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(
                FACE_COUNT * VERTICES_PER_FACE * vertexSize
        )) {
            BufferBuilder builder = new BufferBuilder(
                    bytes,
                    PrimitiveTopology.QUADS,
                    DefaultVertexFormat.POSITION_TEX_COLOR
            );

            // Preserve the exact face order and UV mapping from the previous renderer.
            writeFace(builder,
                    -RADIUS, -RADIUS, -RADIUS, RADIUS, -RADIUS, -RADIUS,
                    RADIUS, RADIUS, -RADIUS, -RADIUS, RADIUS, -RADIUS);
            writeFace(builder,
                    RADIUS, -RADIUS, RADIUS, -RADIUS, -RADIUS, RADIUS,
                    -RADIUS, RADIUS, RADIUS, RADIUS, RADIUS, RADIUS);
            writeFace(builder,
                    RADIUS, -RADIUS, -RADIUS, RADIUS, -RADIUS, RADIUS,
                    RADIUS, RADIUS, RADIUS, RADIUS, RADIUS, -RADIUS);
            writeFace(builder,
                    -RADIUS, -RADIUS, RADIUS, -RADIUS, -RADIUS, -RADIUS,
                    -RADIUS, RADIUS, -RADIUS, -RADIUS, RADIUS, RADIUS);
            writeFace(builder,
                    -RADIUS, RADIUS, -RADIUS, RADIUS, RADIUS, -RADIUS,
                    RADIUS, RADIUS, RADIUS, -RADIUS, RADIUS, RADIUS);
            writeFace(builder,
                    -RADIUS, -RADIUS, RADIUS, RADIUS, -RADIUS, RADIUS,
                    RADIUS, -RADIUS, -RADIUS, -RADIUS, -RADIUS, -RADIUS);

            try (MeshData mesh = builder.buildOrThrow()) {
                return RenderSystem.getDevice().createBuffer(
                        () -> OrbisCraft.MOD_ID + " static space skybox vertices",
                        GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                        mesh.vertexBuffer()
                );
            }
        }
    }

    private static void writeFace(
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
