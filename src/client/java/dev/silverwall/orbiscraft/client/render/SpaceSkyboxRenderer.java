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
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.client.ShipTravelClient;
import dev.silverwall.orbiscraft.client.SpaceMoveClient;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Optional;

public final class SpaceSkyboxRenderer {
    private static final float RADIUS = 96.0F;
    private static final float CELESTIAL_DISTANCE = RADIUS - 10.0F;
    private static final int FACE_COUNT = 6;
    private static final int CELESTIAL_BODY_COUNT = 3;
    private static final int QUAD_COUNT = FACE_COUNT + CELESTIAL_BODY_COUNT;
    private static final int VERTICES_PER_QUAD = 4;
    private static final int INDICES_PER_QUAD = 6;
    private static final int TOTAL_INDEX_COUNT = QUAD_COUNT * INDICES_PER_QUAD;
    private static final String[] FACE_NAMES = {"north", "south", "east", "west", "up", "down"};
    private static final Vector4f WHITE = new Vector4f(1.0F, 1.0F, 1.0F, 1.0F);
    private static final Vector3f ZERO = new Vector3f();
    private static final Matrix4f IDENTITY_TEXTURE = new Matrix4f();
    private static final Identifier TEXTURED_SKYBOX_SHADER =
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "core/space_skybox");

    /*
     * Directions and half-sizes are deliberately kept together so the apparent
     * position and scale of each body can be tuned without changing render code.
     * The billboards are centered around the camera and keep a fixed sky direction.
     */
    private static final CelestialBody[] CELESTIAL_BODIES = {
            new CelestialBody("sun", celestialTexture("sun"), new Vector3f(-0.36F, 0.32F, 0.87F), 4.8F),
            new CelestialBody("earth", celestialTexture("earth"), new Vector3f(0.05F, -0.40F, 0.91F), 11.2F),
            new CelestialBody("moon", celestialTexture("moon"), new Vector3f(0.82F, 0.18F, 0.50F), 2.8F)
    };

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

    private static final RenderPipeline CELESTIAL_PIPELINE = RenderPipeline.builder(MATRICES_PROJECTION_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "pipeline/space_celestials"))
            .withVertexShader(TEXTURED_SKYBOX_SHADER)
            .withFragmentShader(TEXTURED_SKYBOX_SHADER)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withDepthStencilState(Optional.empty())
            .build();

    private static final Identifier[] FACES = {
            texture("north"), texture("south"), texture("east"),
            texture("west"), texture("up"), texture("down")
    };
    private static final TextureHandle[] TEXTURES = new TextureHandle[FACE_COUNT];
    private static final TextureHandle[] CELESTIAL_TEXTURES =
            new TextureHandle[CELESTIAL_BODY_COUNT];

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
     * Geometry uploads, index-buffer resizing and lazy texture lookups happen here.
     */
    /** Returns true in the space dimension or during a trip in its source dimension. */
    public static boolean shouldRenderInCurrentLevel(Minecraft minecraft) {
        return minecraft.level != null
                && (minecraft.level.dimension().equals(ModDimensions.SPACE)
                || ShipTravelClient.isActiveInCurrentDimension(minecraft));
    }

    public static void prepareBeforeSkyPass() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!shouldRenderInCurrentLevel(minecraft)) {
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

        // Resolve textures before the pass so no lazy upload occurs during drawing.
        for (int face = 0; face < FACE_COUNT; face++) {
            TEXTURES[face] = minecraft.getTextureManager().getTexture(FACES[face]);
        }
        for (int body = 0; body < CELESTIAL_BODY_COUNT; body++) {
            CELESTIAL_TEXTURES[body] = minecraft.getTextureManager()
                    .getTexture(CELESTIAL_BODIES[body].texture());
        }

        if (!prepareLogWritten) {
            prepareLogWritten = true;
            OrbisCraft.LOGGER.info(
                    "[SpaceSkybox] Prepared before sky pass. vanilla SkyRenderer.prepare observed={}, " +
                            "vertexBuffer={}, indexBuffer={}, indexType={}, skyTextures={}/{}, celestialTextures={}/{}",
                    vanillaPrepareObserved,
                    vertexBuffer != null,
                    indexBuffer != null,
                    indexType != null,
                    countLoadedTextures(TEXTURES),
                    FACE_COUNT,
                    countLoadedTextures(CELESTIAL_TEXTURES),
                    CELESTIAL_BODY_COUNT
            );
        }
    }

    /**
     * Draws the six opaque sky faces, then the three alpha-blended celestial billboards,
     * directly into LevelRenderer's currently open sky RenderPass.
     *
     * @return true only when all resources were ready and all nine quads were submitted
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

        GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                skyModelView,
                WHITE,
                ZERO,
                IDENTITY_TEXTURE
        );

        // The original six skybox faces remain unchanged and render first.
        renderPass.setPipeline(RenderSystem.getCompiledPipeline(SKYBOX_PIPELINE, renderPass.activeSubpass()));
        renderPass.setUniform("Globals", RenderSystem.getGlobalSettingsUniform());
        renderPass.setUniform("Projection", RenderSystem.getProjectionMatrixBuffer());
        renderPass.setUniform("DynamicTransforms", dynamicTransforms);
        renderPass.setVertexBuffer(0, vertexBuffer.slice());
        renderPass.setIndexBuffer(indexBuffer, indexType);
        for (int face = 0; face < FACE_COUNT; face++) {
            TextureHandle texture = TEXTURES[face];
            renderPass.setUniform("Sampler0", texture.textureView(), texture.sampler());
            renderPass.drawIndexed(INDICES_PER_QUAD, 1, face * INDICES_PER_QUAD, 0, 0);
        }

        // Draw transparent planet sprites after the stars so their alpha is preserved.
        renderPass.setPipeline(RenderSystem.getCompiledPipeline(CELESTIAL_PIPELINE, renderPass.activeSubpass()));
        renderPass.setUniform("Globals", RenderSystem.getGlobalSettingsUniform());
        renderPass.setUniform("Projection", RenderSystem.getProjectionMatrixBuffer());
        renderPass.setVertexBuffer(0, vertexBuffer.slice());
        renderPass.setIndexBuffer(indexBuffer, indexType);
        Minecraft minecraft = Minecraft.getInstance();
        float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float travelProgress = ShipTravelClient.progress(minecraft, partialTick);
        for (int body = 0; body < CELESTIAL_BODY_COUNT; body++) {
            TextureHandle texture = CELESTIAL_TEXTURES[body];
            Matrix4f bodyModelView = celestialModelView(skyModelView, body, travelProgress, partialTick);
            GpuBufferSlice bodyTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                    bodyModelView,
                    WHITE,
                    ZERO,
                    IDENTITY_TEXTURE
            );
            renderPass.setUniform("DynamicTransforms", bodyTransforms);
            renderPass.setUniform("Sampler0", texture.textureView(), texture.sampler());
            int firstIndex = (FACE_COUNT + body) * INDICES_PER_QUAD;
            renderPass.drawIndexed(INDICES_PER_QUAD, 1, firstIndex, 0, 0);
        }

        return true;
    }

    /**
     * Applies the live server-controlled pose to a celestial billboard. The
     * travel cinematic is an extra Earth-only offset layered over the chosen
     * base pose; normal command tuning remains visible outside that journey.
     */
    private static Matrix4f celestialModelView(
            Matrix4f skyModelView,
            int bodyIndex,
            float travelProgress,
            float partialTick
    ) {
        CelestialBody body = CELESTIAL_BODIES[bodyIndex];
        Matrix4f transform = new Matrix4f(skyModelView);
        SpaceMoveClient.Pose configured = SpaceMoveClient.pose(body.name(), partialTick);

        float yaw;
        float pitch;
        float size;
        float spin;
        if (configured == null) {
            Vector3f bakedDirection = new Vector3f(body.direction()).normalize();
            yaw = (float) Math.toDegrees(Math.atan2(-bakedDirection.x, bakedDirection.z));
            pitch = (float) Math.toDegrees(Math.asin(-bakedDirection.y));
            size = body.halfSize();
            spin = 0.0F;
        } else {
            yaw = configured.yaw();
            pitch = configured.pitch();
            size = configured.size();
            spin = configured.spin();
        }

        Vector3f sourceDirection = new Vector3f(body.direction()).normalize();
        Vector3f direction = directionFromYawPitch(yaw, pitch);

        if (bodyIndex == 1 && travelProgress > 0.0F) {
            float easedProgress = travelProgress * travelProgress * (3.0F - 2.0F * travelProgress);
            Vector3f travelTarget = new Vector3f(-0.08F, -0.995F, 0.04F).normalize();
            direction = new Vector3f(
                    direction.x + (travelTarget.x - direction.x) * easedProgress,
                    direction.y + (travelTarget.y - direction.y) * easedProgress,
                    direction.z + (travelTarget.z - direction.z) * easedProgress
            ).normalize();
            size *= 1.0F - 0.90F * easedProgress;
        }

        Vector3f sourceCenter = new Vector3f(sourceDirection).mul(CELESTIAL_DISTANCE);
        Vector3f targetCenter = new Vector3f(direction).mul(CELESTIAL_DISTANCE);
        Quaternionf rotation = new Quaternionf().rotationTo(sourceDirection, direction);
        float halfSpin = (float) Math.toRadians(spin) * 0.5F;
        float sinHalfSpin = (float) Math.sin(halfSpin);
        Quaternionf spinRotation = new Quaternionf(
                sourceDirection.x * sinHalfSpin,
                sourceDirection.y * sinHalfSpin,
                sourceDirection.z * sinHalfSpin,
                (float) Math.cos(halfSpin)
        );
        float scale = size / body.halfSize();

        return transform
                .translate(targetCenter.x, targetCenter.y, targetCenter.z)
                .rotate(rotation)
                .rotate(spinRotation)
                .scale(scale)
                .translate(-sourceCenter.x, -sourceCenter.y, -sourceCenter.z);
    }

    private static Vector3f directionFromYawPitch(float yawDegrees, float pitchDegrees) {
        float yaw = (float) Math.toRadians(yawDegrees);
        float pitch = (float) Math.toRadians(pitchDegrees);
        float horizontal = (float) Math.cos(pitch);
        return new Vector3f(
                -(float) Math.sin(yaw) * horizontal,
                -(float) Math.sin(pitch),
                (float) Math.cos(yaw) * horizontal
        ).normalize();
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
        for (int body = 0; body < CELESTIAL_TEXTURES.length; body++) {
            CELESTIAL_TEXTURES[body] = null;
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
        for (int body = 0; body < CELESTIAL_BODY_COUNT; body++) {
            appendMissing(missing, CELESTIAL_TEXTURES[body] == null,
                    "celestialTexture[" + CELESTIAL_BODIES[body].name() + "]");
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

    private static int countLoadedTextures(TextureHandle[] textures) {
        int loaded = 0;
        for (TextureHandle texture : textures) {
            if (texture != null) {
                loaded++;
            }
        }
        return loaded;
    }

    private static GpuBuffer buildVertexBuffer() {
        int vertexSize = DefaultVertexFormat.POSITION_TEX.getVertexSize();
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(
                QUAD_COUNT * VERTICES_PER_QUAD * vertexSize
        )) {
            BufferBuilder builder = new BufferBuilder(
                    bytes,
                    PrimitiveTopology.QUADS,
                    DefaultVertexFormat.POSITION_TEX
            );

            // Preserve the existing face order and UV mapping exactly.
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

            for (CelestialBody body : CELESTIAL_BODIES) {
                writeCelestialQuad(builder, body);
            }

            try (MeshData mesh = builder.buildOrThrow()) {
                return RenderSystem.getDevice().createBuffer(
                        () -> OrbisCraft.MOD_ID + " static space skybox and celestial vertices",
                        GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                        mesh.vertexBuffer()
                );
            }
        }
    }

    private static void writeCelestialQuad(VertexConsumer buffer, CelestialBody body) {
        Vector3f direction = new Vector3f(body.direction()).normalize();
        Vector3f referenceUp = Math.abs(direction.y) > 0.95F
                ? new Vector3f(0.0F, 0.0F, 1.0F)
                : new Vector3f(0.0F, 1.0F, 0.0F);
        Vector3f right = new Vector3f(referenceUp).cross(direction).normalize();
        Vector3f up = new Vector3f(direction).cross(right).normalize();
        Vector3f center = new Vector3f(direction).mul(CELESTIAL_DISTANCE);
        Vector3f horizontal = new Vector3f(right).mul(body.halfSize());
        Vector3f vertical = new Vector3f(up).mul(body.halfSize());

        Vector3f bottomLeft = new Vector3f(center).sub(horizontal).sub(vertical);
        Vector3f bottomRight = new Vector3f(center).add(horizontal).sub(vertical);
        Vector3f topRight = new Vector3f(center).add(horizontal).add(vertical);
        Vector3f topLeft = new Vector3f(center).sub(horizontal).add(vertical);

        vertex(buffer, bottomLeft.x, bottomLeft.y, bottomLeft.z, 0.0F, 1.0F);
        vertex(buffer, bottomRight.x, bottomRight.y, bottomRight.z, 1.0F, 1.0F);
        vertex(buffer, topRight.x, topRight.y, topRight.z, 1.0F, 0.0F);
        vertex(buffer, topLeft.x, topLeft.y, topLeft.z, 0.0F, 0.0F);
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

    private static Identifier celestialTexture(String body) {
        return Identifier.fromNamespaceAndPath(
                OrbisCraft.MOD_ID,
                "textures/environment/planets/" + body + ".png"
        );
    }

    private record CelestialBody(String name, Identifier texture, Vector3f direction, float halfSize) {
    }
}
