package dev.silverwall.orbiscraft.client;

import dev.silverwall.orbiscraft.network.SpaceMovePayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Map;

/** Smooth client-side interpolation for server-controlled celestial poses. */
public final class SpaceMoveClient {
    private static final Map<String, MoveState> STATES = new HashMap<>();
    private static long clientTicks;

    private SpaceMoveClient() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!client.isPaused()) {
                clientTicks++;
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(SpaceMovePayload.TYPE, (payload, context) ->
                Minecraft.getInstance().execute(() -> apply(payload))
        );

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            STATES.clear();
            clientTicks = 0L;
        });
    }

    private static void apply(SpaceMovePayload payload) {
        STATES.put(payload.body(), new MoveState(
                new Pose(payload.fromYaw(), payload.fromPitch(), payload.fromSize(), payload.fromSpin()),
                new Pose(payload.targetYaw(), payload.targetPitch(), payload.targetSize(), payload.targetSpin()),
                payload.durationTicks(),
                payload.elapsedTicks(),
                clientTicks
        ));
    }

    /**
     * Returns null until the server sends the initial settings. The renderer
     * then keeps its baked defaults, so the sky is still safe before login sync.
     */
    public static Pose pose(String body, float partialTick) {
        MoveState state = STATES.get(body);
        if (state == null) {
            return null;
        }

        if (state.durationTicks() <= 0L) {
            return state.to();
        }

        double elapsed = state.elapsedTicks()
                + Math.max(0L, clientTicks - state.receivedAtClientTick())
                + Math.max(0.0F, Math.min(1.0F, partialTick));
        float progress = (float) Math.max(0.0, Math.min(1.0, elapsed / state.durationTicks()));
        float eased = progress * progress * (3.0F - 2.0F * progress);
        return new Pose(
                normalizeYaw(state.from().yaw() + shortestAngleDelta(
                        state.from().yaw(), state.to().yaw()) * eased),
                lerp(state.from().pitch(), state.to().pitch(), eased),
                lerp(state.from().size(), state.to().size(), eased),
                lerp(state.from().spin(), state.to().spin(), eased)
        );
    }

    private static float normalizeYaw(float yaw) {
        float normalized = yaw % 360.0F;
        if (normalized > 180.0F) {
            normalized -= 360.0F;
        } else if (normalized < -180.0F) {
            normalized += 360.0F;
        }
        return normalized;
    }

    private static float shortestAngleDelta(float from, float to) {
        return normalizeYaw(to - from);
    }

    private static float lerp(float from, float to, float progress) {
        return from + (to - from) * progress;
    }

    public record Pose(float yaw, float pitch, float size, float spin) {
    }

    private record MoveState(
            Pose from,
            Pose to,
            long durationTicks,
            long elapsedTicks,
            long receivedAtClientTick
    ) {
    }
}
