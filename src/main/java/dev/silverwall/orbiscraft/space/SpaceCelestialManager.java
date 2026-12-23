package dev.silverwall.orbiscraft.space;

import dev.silverwall.orbiscraft.network.SpaceMovePayload;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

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

    private static Pose poseFromDirection(float x, float y, float z, float size) {
        double length = Math.sqrt(x * x + y * y + z * z);
        double nx = x / length;
        double ny = y / length;
        double nz = z / length;
        float yaw = (float) Math.toDegrees(Math.atan2(-nx, nz));
        float pitch = (float) Math.toDegrees(Math.asin(-Math.max(-1.0, Math.min(1.0, ny))));
        return new Pose(normalizeYaw(yaw), pitch, size, 0.0F);
    }

    public enum Body {
        SUN("sun", poseFromDirection(-0.36F, 0.32F, 0.87F, 4.8F)),
        EARTH("earth", poseFromDirection(0.05F, -0.40F, 0.91F, 11.2F)),
        MOON("moon", poseFromDirection(0.82F, 0.18F, 0.50F, 2.8F));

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
