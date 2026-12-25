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
import dev.silverwall.orbiscraft.client.ShipCourseClient;
import dev.silverwall.orbiscraft.client.ShipTravelClient;
import dev.silverwall.orbiscraft.client.SpaceMoveClient;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import dev.silverwall.orbiscraft.space.OrbitalModel;
import dev.silverwall.orbiscraft.space.SpaceCelestialManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Optional;

public final class SpaceSkyboxRenderer {
    private static final float RADIUS = 96.0F;
    private static final float CELESTIAL_DISTANCE = RADIUS - 10.0F;
    private static final double SPACE_FADE_START_Y = 450.0;
    private static final double SPACE_FADE_END_Y = 600.0;
    private static final int FACE_COUNT = 6;
    private static final int CELESTIAL_BODY_COUNT = 3;
    private static final int QUAD_COUNT = FACE_COUNT + CELESTIAL_BODY_COUNT + 1 + 6;
    /** Cuad unitario que se orienta y escala para cada cuerpo simulado. */
    private static final int SIM_QUAD = FACE_COUNT + CELESTIAL_BODY_COUNT;
    private static final int CUBE_QUADS = SIM_QUAD + 1;
    /** Mitad del lado del cubo, en radios; las esquinas quedan por debajo de la órbita de la nave. */
    private static final double CUBE_HALF = 0.68;
    /** Normal y "arriba" de cada cara; mismo orden que la textura (3x2). */
    private static final float[][][] CUBE_FACES = {
            {{1, 0, 0}, {0, 1, 0}}, {{-1, 0, 0}, {0, 1, 0}}, {{0, 1, 0}, {0, 0, -1}},
            {{0, -1, 0}, {0, 0, 1}}, {{0, 0, 1}, {0, 1, 0}}, {{0, 0, -1}, {0, 1, 0}}
    };
    private static TextureHandle dustTexture;
    private static final int VERTICES_PER_QUAD = 4;
    private static final int INDICES_PER_QUAD = 6;
    private static final int TOTAL_INDEX_COUNT = QUAD_COUNT * INDICES_PER_QUAD;
    private static final String[] FACE_NAMES = {"north", "south", "east", "west", "up", "down"};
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
            new CelestialBody("sun", celestialTexture("sun"), 22.48F, -18.77F, 4.80F, 0.00F),
            new CelestialBody("earth", celestialTexture("earth"), 0.00F, 90.00F, 140.00F, -87.00F),
            new CelestialBody("moon", celestialTexture("moon"), -38.40F, -11.55F, 12.00F, 0.00F)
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
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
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

    private static final TextureHandle[] SIM_TEXTURES =
            new TextureHandle[OrbitalModel.Body.values().length];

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
     * Returns the spatial-sky opacity for the current camera height.
     * The vanilla atmosphere remains underneath while the space sky fades in.
     * In the dedicated space dimension the transition is always complete.
     */
    public static float spaceSkyOpacity(Minecraft minecraft) {
        if (minecraft.level == null) {
            return 0.0F;
        }
        if (minecraft.level.dimension().equals(ModDimensions.SPACE)) {
            return 1.0F;
        }
        if (minecraft.player == null) {
            return 0.0F;
        }
        return spaceSkyOpacityAtY(minecraft.player.getY());
    }

    /**
     * Smoothly crossfades between the vanilla atmosphere and the space sky:
     * Y=450 -> 0%, Y=525 -> 50%, Y=600 -> 100%.
     */
    static float spaceSkyOpacityAtY(double y) {
        double linear = Math.max(0.0, Math.min(
                1.0, (y - SPACE_FADE_START_Y) / (SPACE_FADE_END_Y - SPACE_FADE_START_Y)
        ));
        return (float) (linear * linear * (3.0 - 2.0 * linear));
    }

    /** The custom pass is needed only after the fade has started or in space. */
    public static boolean shouldRenderInCurrentLevel(Minecraft minecraft) {
        return minecraft.level != null && spaceSkyOpacity(minecraft) > 0.0F;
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

        for (OrbitalModel.Body body : OrbitalModel.Body.values()) {
            SIM_TEXTURES[body.ordinal()] = minecraft.getTextureManager()
                    .getTexture(celestialTexture(
                            "cube/" + body.name().toLowerCase(java.util.Locale.ROOT)));
        }
        dustTexture = minecraft.getTextureManager().getTexture(celestialTexture("moon"));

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
    public static boolean render(
            RenderPass renderPass,
            Matrix4fStack skyModelViewStack,
            float spaceOpacity
    ) {
        float opacity = Math.max(0.0F, Math.min(1.0F, spaceOpacity));
        if (opacity <= 0.0F) {
            return false;
        }

        String missing = describeMissingResources();
        // Applied to the base matrix, so the planets follow the stars.
        // Con /orbiscraft space move se usa el cielo manual; si no, la simulación.
        boolean manual = manualSky();
        Minecraft client = Minecraft.getInstance();
        double time = client.level == null ? 0.0 : client.level.getGameTime()
                + client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        OrbitalModel.Course course = ShipCourseClient.course(client);
        Matrix4f skyModelView = new Matrix4f(skyModelViewStack).mul(manual
                ? new Matrix4f().rotation(skyRotation())
                : shipRotation(OrbitalModel.shipFrame(course, time)));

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

        Vector4f skyColorModulator = new Vector4f(1.0F, 1.0F, 1.0F, opacity);
        GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                skyModelView,
                skyColorModulator,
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
        boolean travelActive = ShipTravelClient.isActiveInCurrentDimension(minecraft);
        float travelProgress = ShipTravelClient.progress(minecraft, partialTick);
        if (!manual) {
            renderSimulation(renderPass, skyModelView, course, time, opacity,
                    travelActive, travelProgress);
            renderStreaks(renderPass, skyModelViewStack, course, time, opacity);
            return true;
        }
        for (int body = 0; body < CELESTIAL_BODY_COUNT; body++) {
            TextureHandle texture = CELESTIAL_TEXTURES[body];
            Matrix4f bodyModelView = celestialModelView(
                    skyModelView, body, travelActive, travelProgress, partialTick
            );
            Vector4f bodyColorModulator = new Vector4f(1.0F, 1.0F, 1.0F, opacity);
            GpuBufferSlice bodyTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                    bodyModelView,
                    bodyColorModulator,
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

    /** Polvo que pasa de delante hacia atrás mientras la nave avanza (frente = -Z). */
    private static void renderStreaks(
            RenderPass renderPass,
            Matrix4fc view,
            OrbitalModel.Course course,
            double time,
            float opacity
    ) {
        float strength = (float) OrbitalModel.thrust(course, time) * opacity;
        if (strength <= 0.01F) {
            return;
        }
        TextureHandle texture = dustTexture;
        renderPass.setUniform("Sampler0", texture.textureView(), texture.sampler());
        for (int i = 0; i < 70; i++) {
            double turn = i * 2.399963; // ángulo áureo: reparte sin agruparse
            double phase = (time * 0.025 + i * 0.618034) % 1.0;
            double theta = Math.toRadians(4 + 140 * phase * phase);
            float cos = (float) Math.cos(turn);
            float sin = (float) Math.sin(turn);
            float st = (float) Math.sin(theta);
            float ct = (float) Math.cos(theta);
            float length = (float) (0.3 + 5.0 * phase) * strength;
            // Columnas: ancho, largo (alejándose del frente) y dirección.
            Matrix4f model = new Matrix4f(view).mul(new Matrix4f(
                    -sin, cos, 0, 0,
                    ct * cos, ct * sin, st, 0,
                    st * cos, st * sin, -ct, 0,
                    0, 0, 0, 1)).scale(0.22F, length, 1.0F);
            float alpha = strength * (float) Math.min(1.0, 4 * phase * (1 - phase));
            renderPass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms()
                    .writeTransform(model, new Vector4f(1.5F, 1.7F, 2.0F, alpha),
                            ZERO, IDENTITY_TEXTURE));
            renderPass.drawIndexed(INDICES_PER_QUAD, 1, SIM_QUAD * INDICES_PER_QUAD, 0, 0);
        }
    }

    private static boolean manualSky() {
        for (SpaceCelestialManager.Body body : SpaceCelestialManager.Body.values()) {
            SpaceMoveClient.Pose pose = SpaceMoveClient.pose(body.id(), 1.0F);
            if (pose == null) {
                continue;
            }
            SpaceCelestialManager.Pose base = body.defaultPose();
            if (Math.abs(pose.yaw() - base.yaw()) > 0.01F
                    || Math.abs(pose.pitch() - base.pitch()) > 0.01F
                    || Math.abs(pose.size() - base.size()) > 0.01F
                    || Math.abs(pose.spin() - base.spin()) > 0.01F) {
                return true;
            }
        }
        return false;
    }

    /** Rotación sistema -> mundo: derecha=+X, arriba=+Y, frente=-Z. */
    private static Matrix4f shipRotation(OrbitalModel.Frame frame) {
        OrbitalModel.Vec r = frame.right();
        OrbitalModel.Vec u = frame.up();
        OrbitalModel.Vec f = frame.forward();
        // JOML recibe columnas; los ejes de la nave son las filas.
        return new Matrix4f(
                (float) r.x(), (float) u.x(), (float) -f.x(), 0,
                (float) r.y(), (float) u.y(), (float) -f.y(), 0,
                (float) r.z(), (float) u.z(), (float) -f.z(), 0,
                0, 0, 0, 1);
    }

    /** Dibuja de lejos a cerca, así el cuerpo más cercano tapa a los demás. */
    private static void renderSimulation(
            RenderPass renderPass,
            Matrix4f skyModelView,
            OrbitalModel.Course course,
            double time,
            float opacity,
            boolean cinematic,
            float cinematicProgress
    ) {
        OrbitalModel.Vec ship = OrbitalModel.shipPosition(course, time);
        OrbitalModel.Body[] bodies = OrbitalModel.Body.values().clone();
        Arrays.sort(bodies, Comparator.comparingDouble(
                (OrbitalModel.Body body) -> OrbitalModel.position(body, time).sub(ship).length())
                .reversed());

        OrbitalModel.Vec sun = OrbitalModel.position(OrbitalModel.Body.SUN, time);
        for (OrbitalModel.Body body : bodies) {
            OrbitalModel.Vec centre = OrbitalModel.position(body, time);
            OrbitalModel.Vec offset = centre.sub(ship);
            double distance = offset.length();
            // El cubo se acerca hasta la bóveda conservando la perspectiva.
            double scale = CELESTIAL_DISTANCE / Math.max(1.0E-6, distance);
            double half = body.radius * CUBE_HALF;
            if (cinematic && body == OrbitalModel.Body.TERRA) {
                // Durante el ascenso la Tierra se encoge hasta su tamaño de órbita.
                double eased = cinematicProgress * cinematicProgress * (3 - 2 * cinematicProgress);
                half *= 1.0 + 0.2 * (1.0 - eased);
            }
            // Muy lejos se ve al menos como un punto.
            float size = (float) Math.max(half * scale, CELESTIAL_DISTANCE * 0.004);
            OrbitalModel.Vec place = offset.normalize().mul(CELESTIAL_DISTANCE);

            // Rotación propia sobre un eje inclinado.
            float spin = (float) (Math.PI * 2.0 * (time % body.spinPeriod) / body.spinPeriod);
            Matrix4f rotation = new Matrix4f()
                    .rotateZ((float) Math.toRadians(body.tilt))
                    .rotateY(spin);
            OrbitalModel.Vec light = sun.sub(centre).normalize();
            TextureHandle texture = SIM_TEXTURES[body.ordinal()];
            renderPass.setUniform("Sampler0", texture.textureView(), texture.sampler());

            for (int face = 0; face < CUBE_FACES.length; face++) {
                float[] n = CUBE_FACES[face][0];
                Vector3f normal = rotation.transformDirection(new Vector3f(n[0], n[1], n[2]));
                // Sin buffer de profundidad: solo se dibujan las caras que miran a la nave.
                double facing = -(normal.x * offset.x() + normal.y * offset.y()
                        + normal.z * offset.z());
                if (facing <= half) {
                    continue;
                }
                float shade = body == OrbitalModel.Body.SUN ? 1.0F : (float) (0.3 + 0.7 * Math.max(0.0,
                        normal.x * light.x() + normal.y * light.y() + normal.z * light.z()));
                Matrix4f model = new Matrix4f(skyModelView)
                        .translate((float) place.x(), (float) place.y(), (float) place.z())
                        .mul(rotation)
                        .scale(size);
                renderPass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms()
                        .writeTransform(model, new Vector4f(shade, shade, shade, opacity),
                                ZERO, IDENTITY_TEXTURE));
                renderPass.drawIndexed(INDICES_PER_QUAD, 1,
                        (CUBE_QUADS + face) * INDICES_PER_QUAD, 0, 0);
            }
        }
    }

    /** Polvo que pasa de delante hacia atrás mientras la nave avanza (frente = -Z). */
    private static void renderStreaks(
            RenderPass renderPass,
            Matrix4fc view,
            OrbitalModel.Course course,
            double time,
            float opacity
    ) {
        float strength = (float) OrbitalModel.thrust(course, time) * opacity;
        if (strength <= 0.01F) {
            return;
        }
        TextureHandle texture = dustTexture;
        renderPass.setUniform("Sampler0", texture.textureView(), texture.sampler());
        for (int i = 0; i < 70; i++) {
            double turn = i * 2.399963; // ángulo áureo: reparte sin agruparse
            double phase = (time * 0.025 + i * 0.618034) % 1.0;
            double theta = Math.toRadians(4 + 140 * phase * phase);
            float cos = (float) Math.cos(turn);
            float sin = (float) Math.sin(turn);
            float st = (float) Math.sin(theta);
            float ct = (float) Math.cos(theta);
            float length = (float) (0.3 + 5.0 * phase) * strength;
            // Columnas: ancho, largo (alejándose del frente) y dirección.
            Matrix4f model = new Matrix4f(view).mul(new Matrix4f(
                    -sin, cos, 0, 0,
                    ct * cos, ct * sin, st, 0,
                    st * cos, st * sin, -ct, 0,
                    0, 0, 0, 1)).scale(0.22F, length, 1.0F);
            float alpha = strength * (float) Math.min(1.0, 4 * phase * (1 - phase));
            renderPass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms()
                    .writeTransform(model, new Vector4f(1.5F, 1.7F, 2.0F, alpha),
                            ZERO, IDENTITY_TEXTURE));
            renderPass.drawIndexed(INDICES_PER_QUAD, 1, SIM_QUAD * INDICES_PER_QUAD, 0, 0);
        }
    }

    private static boolean manualSky() {
        for (SpaceCelestialManager.Body body : SpaceCelestialManager.Body.values()) {
            SpaceMoveClient.Pose pose = SpaceMoveClient.pose(body.id(), 1.0F);
            if (pose == null) {
                continue;
            }
            SpaceCelestialManager.Pose base = body.defaultPose();
            if (Math.abs(pose.yaw() - base.yaw()) > 0.01F
                    || Math.abs(pose.pitch() - base.pitch()) > 0.01F
                    || Math.abs(pose.size() - base.size()) > 0.01F
                    || Math.abs(pose.spin() - base.spin()) > 0.01F) {
                return true;
            }
        }
        return false;
    }

    /** Rotación sistema -> mundo: derecha=+X, arriba=+Y, frente=-Z. */
    private static Matrix4f shipRotation(OrbitalModel.Frame frame) {
        OrbitalModel.Vec r = frame.right();
        OrbitalModel.Vec u = frame.up();
        OrbitalModel.Vec f = frame.forward();
        // JOML recibe columnas; los ejes de la nave son las filas.
        return new Matrix4f(
                (float) r.x(), (float) u.x(), (float) -f.x(), 0,
                (float) r.y(), (float) u.y(), (float) -f.y(), 0,
                (float) r.z(), (float) u.z(), (float) -f.z(), 0,
                0, 0, 0, 1);
    }

    /** Dibuja de lejos a cerca, así el cuerpo más cercano tapa a los demás. */
    private static void renderSimulation(
            RenderPass renderPass,
            Matrix4f skyModelView,
            OrbitalModel.Course course,
            double time,
            float opacity,
            boolean cinematic,
            float cinematicProgress
    ) {
        OrbitalModel.Vec ship = OrbitalModel.shipPosition(course, time);
        OrbitalModel.Body[] bodies = OrbitalModel.Body.values().clone();
        Arrays.sort(bodies, Comparator.comparingDouble(
                (OrbitalModel.Body body) -> OrbitalModel.position(body, time).sub(ship).length())
                .reversed());

        for (OrbitalModel.Body body : bodies) {
            OrbitalModel.Vec offset = OrbitalModel.position(body, time).sub(ship);
            double angle = OrbitalModel.angularRadius(body, offset.length());
            if (cinematic && body == OrbitalModel.Body.TERRA) {
                // Durante el ascenso la Tierra se encoge hasta su tamaño de órbita.
                double eased = cinematicProgress * cinematicProgress * (3 - 2 * cinematicProgress);
                angle = Math.toRadians(60) + (angle - Math.toRadians(60)) * eased;
            }
            // El disco ocupa 48 de los 64 píxeles (el Sol, 44).
            float margin = body == OrbitalModel.Body.SUN ? 64.0F / 44.0F : 4.0F / 3.0F;
            float half = (float) Math.tan(angle) * CELESTIAL_DISTANCE * margin;

            OrbitalModel.Vec dir = offset.normalize();
            OrbitalModel.Vec reference = Math.abs(dir.y()) > 0.95
                    ? new OrbitalModel.Vec(1, 0, 0) : new OrbitalModel.Vec(0, 1, 0);
            OrbitalModel.Vec right = dir.cross(reference).normalize();
            OrbitalModel.Vec up = right.cross(dir);
            Matrix4f model = new Matrix4f(skyModelView).mul(new Matrix4f(
                    (float) right.x(), (float) right.y(), (float) right.z(), 0,
                    (float) up.x(), (float) up.y(), (float) up.z(), 0,
                    (float) dir.x(), (float) dir.y(), (float) dir.z(), 0,
                    0, 0, 0, 1)).scale(half, half, 1.0F);

            Vector4f tint = new Vector4f(
                    (body.color >> 16 & 255) / 255.0F,
                    (body.color >> 8 & 255) / 255.0F,
                    (body.color & 255) / 255.0F,
                    opacity);
            TextureHandle texture = SIM_TEXTURES[body.ordinal()];
            renderPass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms()
                    .writeTransform(model, tint, ZERO, IDENTITY_TEXTURE));
            renderPass.setUniform("Sampler0", texture.textureView(), texture.sampler());
            renderPass.drawIndexed(INDICES_PER_QUAD, 1, SIM_QUAD * INDICES_PER_QUAD, 0, 0);
        }
    }

    /** Server-controlled rotation of the whole sky, used to simulate the ship turning. */
    private static Quaternionf skyRotation() {
        float partialTick = Minecraft.getInstance().getDeltaTracker()
                .getGameTimeDeltaPartialTick(false);
        SpaceMoveClient.Pose pose = SpaceMoveClient.pose("skybox", partialTick);
        if (pose == null) {
            return new Quaternionf();
        }
        return new Quaternionf()
                .rotateY((float) Math.toRadians(-pose.yaw()))
                .rotateX((float) Math.toRadians(pose.pitch()))
                .rotateZ((float) Math.toRadians(pose.spin()));
    }

    /**
     * Applies the live server-controlled pose to a celestial billboard. During
     * travel, only Earth's size is animated from 200 to its orbital default;
     * its direction and spin remain fixed, as do the Sun and Moon.
     */
    private static Matrix4f celestialModelView(
            Matrix4f skyModelView,
            int bodyIndex,
            boolean travelActive,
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
            yaw = body.yaw();
            pitch = body.pitch();
            size = body.halfSize();
            spin = body.spin();
        } else {
            yaw = configured.yaw();
            pitch = configured.pitch();
            size = configured.size();
            spin = configured.spin();
        }

        Vector3f sourceDirection = directionFromYawPitch(body.yaw(), body.pitch());
        Vector3f direction = directionFromYawPitch(yaw, pitch);

        if (bodyIndex == 1 && travelActive) {
            float easedProgress = travelProgress * travelProgress * (3.0F - 2.0F * travelProgress);
            size = 200.0F + (body.halfSize() - 200.0F) * easedProgress;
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
            writeFace(builder,
                    -1, -1, CELESTIAL_DISTANCE, 1, -1, CELESTIAL_DISTANCE,
                    1, 1, CELESTIAL_DISTANCE, -1, 1, CELESTIAL_DISTANCE);
            for (int face = 0; face < CUBE_FACES.length; face++) {
                writeCubeFace(builder, face);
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
        Vector3f direction = directionFromYawPitch(body.yaw(), body.pitch());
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

    private static void writeCubeFace(VertexConsumer buffer, int face) {
        float[] n = CUBE_FACES[face][0];
        float[] t = CUBE_FACES[face][1];
        // derecha = arriba x normal, vista desde fuera
        float[] r = {t[1] * n[2] - t[2] * n[1], t[2] * n[0] - t[0] * n[2], t[0] * n[1] - t[1] * n[0]};
        float u0 = (face % 3) / 3.0F;
        float u1 = u0 + 1.0F / 3.0F;
        float v0 = (face / 3) / 2.0F;
        float v1 = v0 + 0.5F;
        vertex(buffer, n[0] - r[0] - t[0], n[1] - r[1] - t[1], n[2] - r[2] - t[2], u0, v1);
        vertex(buffer, n[0] + r[0] - t[0], n[1] + r[1] - t[1], n[2] + r[2] - t[2], u1, v1);
        vertex(buffer, n[0] + r[0] + t[0], n[1] + r[1] + t[1], n[2] + r[2] + t[2], u1, v0);
        vertex(buffer, n[0] - r[0] + t[0], n[1] - r[1] + t[1], n[2] - r[2] + t[2], u0, v0);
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

    private record CelestialBody(
            String name,
            Identifier texture,
            float yaw,
            float pitch,
            float halfSize,
            float spin
    ) {
    }
}
