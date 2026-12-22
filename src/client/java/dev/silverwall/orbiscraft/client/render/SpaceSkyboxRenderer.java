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
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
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
    private static final Identifier TEXTURED_SKYBOX_SHADER =
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "core/space_skybox");

    /*
     * Follow the sky-only layout used by Nuit: the shader consumes projection,
     * dynamic transforms, globals and a texture sampler, but no fog or lighting.
     */
    private static final RenderPipeline.Snippet MATRICES_PROJECTION_SNIPPET = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.GLOBALS)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .buildSnippet();

    private static final RenderPipeline SKYBOX_PIPELINE = RenderPipeline.builder(MATRICES_PROJECTION_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "pipeline/space_skybox"))
            .withVertexShader(TEXTURED_SKYBOX_SHADER)
            .withFragmentShader(TEXTURED_SKYBOX_SHADER)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(Optional.empty())
            .build();

    private static final Identifier[] FACES = {
            texture("north"), texture("south"), texture("east"),
            texture("west"), texture("up"), texture("down")
    };
    private static final TextureHandle[] TEXTURES = new TextureHandle[FACE_COUNT];

    // The vertex data is immutable and uploaded once, before Minecraft opens the sky pass.
    private static GpuBuffer vertexBuffer;
    // The shared quad index buffer is requested/resized on every pre-sky preparation.
    private static GpuBuffer indexBuffer;
    private static IndexType indexType;

    private static boolean vanillaPrepareObserved;
    private static boolean vanillaPrepareLogWritten;
    private static boolean prepareLogWritten;
    private static boolean renderLogWritten;

    private SpaceSkyboxRenderer() {
    }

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
     * Called from LevelRenderer.addSkyPass, before the sky RenderPass is opened.
     * All geometry uploads, index-buffer resizing and lazy texture lookups happen here.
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
        indices.requestIndexCount(TOTAL_INDEX_COUNT);
        indices.resizeToRequestedIndexCount();
        indexBuffer = indices.getBuffer();
        indexType = indices.type();

        // TextureManager.getTexture may lazily create/upload a texture: resolve all six pre-pass.
        for (int face = 0; face < FACE_COUNT; face++) {
            TEXTURES[face] = minecraft.getTextureManager().getTexture(FACES[face]);
        }

        if (!prepareLogWritten) {
            prepareLogWritten = true;
            OrbisCraft.LOGGER.info(
                    "[SpaceSkybox] Prepared before sky pass. vanilla SkyRenderer.prepare observed={}, " +
                            "vertexBuffer={}, indexBuffer={}, indexType={}, textures={}/{}",
                    vanillaPrepareObserved,
                    vertexBuffer != null,
                    indexBuffer != null,
                    indexType != null,
                    countLoadedTextures(),
                    FACE_COUNT
            );
        }
    }

    /**
     * Draws directly into the RenderPass supplied by LevelRenderer's sky-pass call site.
     * The matrix is captured at that exact point and has already had camera translation removed.
     *
     * @return true only when all custom resources were ready and all six faces were submitted
     */
    public static boolean render(RenderPass renderPass, Matrix4fStack skyModelViewStack) {
        String missing = describeMissingResources();
        Matrix4f skyModelView = new Matrix4f(skyModelViewStack);

        if (!renderLogWritten) {
            renderLogWritten = true;
            OrbisCraft.LOGGER.info(
                    "[SpaceSkybox] Render wrapper reached. missing={}, skyModelView={}",
                    missing.isEmpty() ? "none" : missing,
                    skyModelView
            );
        }

        if (!missing.isEmpty()) {
            return false;
        }

        // Nuit creates per-draw dynamic transforms from the live sky matrix at the render call site.
        GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                skyModelView,
                WHITE,
                ZERO,
                IDENTITY_TEXTURE
        );

        renderPass.setPipeline(RenderSystem.getCompiledPipeline(SKYBOX_PIPELINE, renderPass.activeSubpass()));
        renderPass.setUniform("Globals", RenderSystem.getGlobalSettingsUniform());
        renderPass.setUniform("Projection", RenderSystem.getProjectionMatrixBuffer());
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

    public static void close() {
        if (vertexBuffer != null) {
            vertexBuffer.close();
            vertexBuffer = null;
        }

        indexBuffer = null;
        indexType = null;

        for (int face = 0; face < TEXTURES.length; face++) {
            TEXTURES[face] = null;
        }
    }

    private static String describeMissingResources() {
        StringBuilder missing = new StringBuilder();
        appendMissing(missing, vertexBuffer == null, "vertexBuffer");
        appendMissing(missing, indexBuffer == null, "indexBuffer");
        appendMissing(missing, indexType == null, "indexType");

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
        int vertexSize = DefaultVertexFormat.POSITION_TEX.getVertexSize();
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(
                FACE_COUNT * VERTICES_PER_FACE * vertexSize
        )) {
            BufferBuilder builder = new BufferBuilder(
                    bytes,
                    PrimitiveTopology.QUADS,
                    DefaultVertexFormat.POSITION_TEX
            );

            // Preserve the current face order and UV mapping exactly.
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
        buffer.addVertex(x, y, z).setUv(u, v);
    }

    private static Identifier texture(String face) {
        return Identifier.fromNamespaceAndPath(
                OrbisCraft.MOD_ID,
                "textures/environment/sky/space/" + face + ".png"
        );
    }
}
