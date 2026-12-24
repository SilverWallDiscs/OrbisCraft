package dev.silverwall.orbiscraft.space;

import dev.silverwall.orbiscraft.network.SpaceMovePayload;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * Server-authoritative celestial pose controls used by /orbiscraft space.
 * Transitions are intentionally temporary tuning state and reset when a
 * server starts; each connected player receives the same transition snapshot.
 */
public final class SpaceCelestialManager {
    private static final Map<Body, Motion> MOTIONS = new EnumMap<>(Body.class);

    static {
        resetToDefaults();
    }

    private SpaceCelestialManager() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> resetToDefaults());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                syncPlayer(handler.getPlayer(), server));
    }

    public static Body body(String name) {
        if (name == null) {
            return null;
        }
        String normalized = name.toLowerCase(Locale.ROOT);
        for (Body body : Body.values()) {
            if (body.id.equals(normalized)) {
                return body;
            }
        }
        return null;
    }

    public static Pose current(Body body, long gameTime) {
        Motion motion = MOTIONS.get(body);
        return motion == null ? body.defaultPose : motion.sample(gameTime);
    }

    public static Pose target(Body body) {
        Motion motion = MOTIONS.get(body);
        return motion == null ? body.defaultPose : motion.to;
    }

    public static void move(
            MinecraftServer server,
            Body body,
            Pose target,
            long durationTicks
    ) {
        long now = server.overworld().getGameTime();
        Pose from = current(body, now);
        Pose safeTarget = new Pose(
                normalizeYaw(target.yaw()),
                clamp(target.pitch(), -90.0F, 90.0F),
                clamp(target.size(), 0.1F, 200.0F),
                target.spin()
        );
        Motion motion = new Motion(from, safeTarget, now, Math.max(0L, durationTicks));
        MOTIONS.put(body, motion);
        syncBody(server, body, now);
    }

    public static void syncPlayer(ServerPlayer player, MinecraftServer server) {
        long now = server.overworld().getGameTime();
        for (Body body : Body.values()) {
            send(player, body, MOTIONS.get(body), now);
        }
    }

    private static void syncBody(MinecraftServer server, Body body, long now) {
        Motion motion = MOTIONS.get(body);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            send(player, body, motion, now);
        }
    }

    private static void send(ServerPlayer player, Body body, Motion motion, long now) {
        long elapsed = motion.durationTicks <= 0L
                ? 0L
                : Math.max(0L, Math.min(motion.durationTicks, now - motion.startGameTime));
        ServerPlayNetworking.send(player, new SpaceMovePayload(
                body.id,
                motion.from.yaw(),
                motion.from.pitch(),
                motion.from.size(),
                motion.from.spin(),
                motion.to.yaw(),
                motion.to.pitch(),
                motion.to.size(),
                motion.to.spin(),
                motion.durationTicks,
                elapsed
        ));
    }

    private static void resetToDefaults() {
        MOTIONS.clear();
        for (Body body : Body.values()) {
            MOTIONS.put(body, new Motion(body.defaultPose, body.defaultPose, 0L, 0L));
        }
    }

    /**
     * Returns the sky rotation (yaw, pitch, roll as spin) that carries a body
     * from where it is now to the given look direction, by the shortest turn.
     * The order matches the client renderer: Y(-yaw) * X(pitch) * Z(roll).
     */
    public static Pose aimSky(Pose sky, Pose body, float lookX, float lookY, float lookZ) {
        Quaternionf current = rotation(sky);
        float bodyYaw = (float) Math.toRadians(body.yaw());
        float bodyPitch = (float) Math.toRadians(body.pitch());
        Vector3f from = current.transform(new Vector3f(
                (float) (-Math.sin(bodyYaw) * Math.cos(bodyPitch)),
                (float) -Math.sin(bodyPitch),
                (float) (Math.cos(bodyYaw) * Math.cos(bodyPitch))));
        Quaternionf turned = new Quaternionf()
                .rotationTo(from, new Vector3f(lookX, lookY, lookZ).normalize())
                .mul(current);

        Vector3f right = turned.transform(new Vector3f(1.0F, 0.0F, 0.0F));
        Vector3f up = turned.transform(new Vector3f(0.0F, 1.0F, 0.0F));
        Vector3f forward = turned.transform(new Vector3f(0.0F, 0.0F, 1.0F));
        double pitch = Math.asin(Math.max(-1.0, Math.min(1.0, -forward.y)));
        double yaw;
        double roll;
        if (Math.hypot(right.y, up.y) < 1.0E-4) {
            // Looking straight up or down: keep roll at zero.
            roll = 0.0;
            yaw = Math.atan2(right.z, right.x);
        } else {
            roll = Math.atan2(right.y, up.y);
            yaw = Math.atan2(-forward.x, forward.z);
        }
        // Stay close to the current roll so the transition does not unwind old spins.
        float targetRoll = sky.spin() + normalizeYaw((float) Math.toDegrees(roll) - sky.spin());
        return new Pose((float) Math.toDegrees(yaw), (float) Math.toDegrees(pitch), sky.size(), targetRoll);
    }

    private static Quaternionf rotation(Pose sky) {
        return new Quaternionf()
                .rotateY((float) Math.toRadians(-sky.yaw()))
                .rotateX((float) Math.toRadians(sky.pitch()))
                .rotateZ((float) Math.toRadians(sky.spin()));
    }

    /** Converts a world look direction into the coordinates of the rotated sky. */
    public static Vector3f toSkyLocal(Pose sky, float x, float y, float z) {
        return rotation(sky).conjugate().transform(new Vector3f(x, y, z));
    }

    public static float normalizeYaw(float yaw) {
        float normalized = yaw % 360.0F;
        if (normalized > 180.0F) {
            normalized -= 360.0F;
        } else if (normalized < -180.0F) {
            normalized += 360.0F;
        }
        return normalized;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float shortestAngleDelta(float from, float to) {
        return normalizeYaw(to - from);
    }

    private static float lerp(float from, float to, float progress) {
        return from + (to - from) * progress;
    }

    public enum Body {
        SUN("sun", new Pose(22.48F, -18.77F, 4.80F, 0.00F)),
        EARTH("earth", new Pose(0.00F, 90.00F, 140.00F, -87.00F)),
        MOON("moon", new Pose(-38.40F, -11.55F, 12.00F, 0.00F)),
        // Rotates the stars and every planet together; spin is the roll, size is unused.
        SKYBOX("skybox", new Pose(0.00F, 0.00F, 1.00F, 0.00F));

        private final String id;
        private final Pose defaultPose;

        Body(String id, Pose defaultPose) {
            this.id = id;
            this.defaultPose = defaultPose;
        }

        public String id() {
            return id;
        }

        public Pose defaultPose() {
            return defaultPose;
        }
    }

    public record Pose(float yaw, float pitch, float size, float spin) {
    }

    private record Motion(Pose from, Pose to, long startGameTime, long durationTicks) {
        private Pose sample(long gameTime) {
            if (durationTicks <= 0L) {
                return to;
            }
            float progress = (float) Math.max(0.0, Math.min(
                    1.0,
                    (double) (gameTime - startGameTime) / durationTicks
            ));
            float eased = progress * progress * (3.0F - 2.0F * progress);
            return new Pose(
                    normalizeYaw(from.yaw() + shortestAngleDelta(from.yaw(), to.yaw()) * eased),
                    lerp(from.pitch(), to.pitch(), eased),
                    lerp(from.size(), to.size(), eased),
                    lerp(from.spin(), to.spin(), eased)
            );
        }
    }
}
