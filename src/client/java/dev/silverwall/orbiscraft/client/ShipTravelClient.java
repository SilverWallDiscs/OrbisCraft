package dev.silverwall.orbiscraft.client;

import java.util.Locale;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.network.ShipTravelPayload;
import dev.silverwall.orbiscraft.network.SpaceFallSnapshotAckPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;

/**
 * Client-side, server-clocked A-E travel sequence. It never replaces the
 * player's camera with a temporary entity; the overlay is layered over the
 * existing view and the original camera entity is restored on every exit.
 */
public final class ShipTravelClient {
    private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath(
            "orbiscraft", "ship_travel"
    );
    private static final long TERMINAL_DISPLAY_TICKS = 90L;
    private static final long ARRIVAL_FADE_TICKS = 36L;

    private static volatile TravelState state = TravelState.EMPTY;
    private static TextureTarget dimensionSnapshot;
    private static boolean dimensionSnapshotValid;
    private static long clientTicks;
    private static Entity capturedCameraEntity;
    private static boolean capturedCameraWasPlayer;

    private ShipTravelClient() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!client.isPaused()) {
                clientTicks++;
            }
            if (isTerminal(state.phase())
                    && !(client.gui.screen() instanceof LevelLoadingScreen)
                    && clientTicks - state.phaseStartedAtClientTick() >= TERMINAL_DISPLAY_TICKS) {
                clear(client);
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(ShipTravelPayload.TYPE, (payload, context) ->
                Minecraft.getInstance().execute(() -> apply(payload))
        );

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            restoreCamera(client);
            releaseDimensionSnapshot();
            state = TravelState.EMPTY;
            clientTicks = 0L;
        });

        HudElementRegistry.addLast(HUD_ID, ShipTravelClient::render);
    }

    private static void apply(ShipTravelPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (payload == null || "IDLE".equals(payload.phase())) {
            clear(minecraft);
            return;
        }

        TravelState previous = state;
        boolean changedPhase = !previous.phase().equals(payload.phase());
        boolean changedRoute = !previous.sourceDimension().equals(payload.sourceDimension())
                || !previous.destinationDimension().equals(payload.destinationDimension());
        boolean startingMaterialization = "MATERIALIZING".equals(payload.phase())
                && (changedPhase || changedRoute);

        if (payload.active() && !previous.active()) {
            captureCamera(minecraft);
        }
        if (startingMaterialization) {
            // Capture before vanilla receives Respawn and replaces the source
            // world with LevelLoadingScreen. This is the last actual source frame.
            captureDimensionSnapshot(minecraft);
        }

        long phaseStarted = changedPhase
                ? clientTicks
                : previous.phaseStartedAtClientTick();
        state = new TravelState(
                payload.active(),
                payload.phase(),
                payload.sourceDimension(),
                payload.destinationDimension(),
                payload.elapsedTicks(),
                payload.durationTicks(),
                clientTicks,
                phaseStarted
        );

        if (startingMaterialization && isSpaceFallRescue(payload)
                && ClientPlayNetworking.canSend(SpaceFallSnapshotAckPayload.TYPE)) {
            // The server waits for this acknowledgement before teleporting,
            // guaranteeing that the source-space frame has been copied.
            ClientPlayNetworking.send(new SpaceFallSnapshotAckPayload());
        }

        if (isTerminal(payload.phase())) {
            // The server controls the teleported yaw/pitch. Restore only the
            // camera entity if something else replaced it during the overlay.
            restoreCamera(minecraft);
        }
    }

    private static boolean isSpaceFallRescue(ShipTravelPayload payload) {
        return "orbiscraft:space".equals(payload.sourceDimension())
                && "minecraft:overworld".equals(payload.destinationDimension());
    }

    /** True while the server-clocked cinematic is active in its source world. */
    public static boolean isActiveInCurrentDimension(Minecraft minecraft) {
        return state.active() && isInCurrentDimension(minecraft, state.sourceDimension());
    }

    /** Smooth progress between the once-per-second authoritative server snapshots. */
    public static float progress(Minecraft minecraft, float partialTick) {
        TravelState current = state;
        if (!current.active() || !isInCurrentDimension(minecraft, current.sourceDimension())
                || current.durationTicks() <= 0L) {
            return 0.0F;
        }

        double estimatedElapsed = current.elapsedTicks()
                + Math.max(0L, clientTicks - current.receivedAtClientTick())
                + Math.max(0.0F, Math.min(1.0F, partialTick));
        return (float) Math.min(1.0, estimatedElapsed / current.durationTicks());
    }

    /**
     * The dimension change opens Minecraft's own LevelLoadingScreen, which is
     * rendered separately from HUD elements. Keep the OrbisCraft transition
     * visible while that screen is active, including the first ticks after the
     * destination level is received.
     */
    public static boolean shouldOverrideVanillaLoadingScreen() {
        String phase = state.phase();
        return dimensionSnapshotValid
                && ("MATERIALIZING".equals(phase) || "ARRIVAL".equals(phase));
    }

    /**
     * Keeps the last rendered travel frame on screen while Minecraft swaps
     * dimensions. The loading screen still ticks normally and closes when the
     * destination level is ready; only its visual output is replaced.
     */
    public static void renderVanillaLoadingScreen(GuiGraphicsExtractor graphics) {
        if (!shouldOverrideVanillaLoadingScreen()) {
            return;
        }
        TextureTarget snapshot = dimensionSnapshot;
        if (snapshot == null || snapshot.getColorTextureView() == null) {
            return;
        }

        graphics.blit(
                snapshot.getColorTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                0,
                0,
                graphics.guiWidth(),
                graphics.guiHeight(),
                // Rotate only the captured image by 180 degrees. The destination
                // rectangle remains upright, so the vanilla loading screen itself
                // is never transformed.
                1.0F,
                0.0F,
                1.0F,
                0.0F
        );
    }

    private static void captureDimensionSnapshot(Minecraft minecraft) {
        try {
            RenderSystem.assertOnRenderThread();
            RenderTarget source = minecraft.gameRenderer.mainRenderTarget();
            if (source.getColorTextureView() == null || source.width <= 0 || source.height <= 0) {
                throw new IllegalStateException("The main render target has no readable color texture");
            }

            if (dimensionSnapshot == null
                    || dimensionSnapshot.width != source.width
                    || dimensionSnapshot.height != source.height) {
                releaseDimensionSnapshot();
                dimensionSnapshot = new TextureTarget(
                        "OrbisCraft dimension transition frame",
                        source.width,
                        source.height,
                        GpuFormat.RGBA8_UNORM,
                        null
                );
            }

            dimensionSnapshot.copyColorFrom(source);
            dimensionSnapshotValid = dimensionSnapshot.getColorTextureView() != null;
            if (!dimensionSnapshotValid) {
                throw new IllegalStateException("The dimension transition snapshot was not created");
            }
        } catch (RuntimeException exception) {
            dimensionSnapshotValid = false;
            OrbisCraft.LOGGER.warn(
                    "Could not capture the last ship-travel frame; the vanilla loading screen will remain available.",
                    exception
            );
        }
    }

    private static void releaseDimensionSnapshot() {
        if (dimensionSnapshot != null) {
            dimensionSnapshot.destroyBuffers();
            dimensionSnapshot = null;
        }
        dimensionSnapshotValid = false;
    }

    private static void render(GuiGraphicsExtractor graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        TravelState current = state;
        if (minecraft.player == null || !isVisibleInCurrentDimension(minecraft, current)) {
            return;
        }

        switch (current.phase()) {
            case "CINEMATIC" -> renderTravelPanel(graphics, minecraft, current);
            case "COMPLETE", "FAILED" -> renderTerminalOverlay(graphics, minecraft, current);
            default -> {
                // Dimension materialization is represented by the frozen last
                // frame, not a title card, dark overlay, or arrival fade.
            }
        }
    }

    private static void renderTravelPanel(
            GuiGraphicsExtractor graphics,
            Minecraft minecraft,
            TravelState current
    ) {
        float progress = progress(
                minecraft,
                minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false)
        );
        double elapsed = current.elapsedTicks()
                + Math.max(0L, clientTicks - current.receivedAtClientTick());
        long remainingTicks = Math.max(0L, current.durationTicks() - (long) Math.floor(elapsed));
        long remainingSeconds = (remainingTicks + 19L) / 20L;
        String time = String.format(
                Locale.ROOT,
                "%02d:%02d",
                remainingSeconds / 60L,
                remainingSeconds % 60L
        );

        int stage = stageForProgress(progress);
        Component destination = Component.literal(destinationLabel(current.destinationDimension()));
        Component title = Component.translatable(
                "hud.orbiscraft.ship.travel.destination", destination
        );
        Component stageTitle = Component.translatable(stageKey(stage));
        Component subtitle = Component.translatable(
                "hud.orbiscraft.ship.travel.remaining", time
        );

        int panelWidth = Math.max(224,
                Math.max(minecraft.font.width(title), Math.max(
                        minecraft.font.width(stageTitle), minecraft.font.width(subtitle)
                )) + 24);
        int panelHeight = 60;
        int left = (graphics.guiWidth() - panelWidth) / 2;
        int top = 12;
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xC0101420);
        graphics.fill(left, top, left + panelWidth, top + 2, 0xFF6FC5E8);
        graphics.text(minecraft.font, title, left + 12, top + 6, 0xFFFFFFFF, true);
        graphics.text(minecraft.font, stageTitle, left + 12, top + 19, 0xFF91D9F5, true);
        graphics.text(minecraft.font, subtitle, left + 12, top + 32, 0xFFE0E8F0, true);

        drawStageRail(graphics, left + 12, top + 45, panelWidth - 24, stage, progress);
    }

    private static void drawStageRail(
            GuiGraphicsExtractor graphics,
            int left,
            int top,
            int width,
            int activeStage,
            float progress
    ) {
        int gap = 4;
        int segmentWidth = (width - gap * 4) / 5;
        for (int index = 0; index < 5; index++) {
            int x = left + index * (segmentWidth + gap);
            int right = x + segmentWidth;
            graphics.fill(x, top, right, top + 4, 0xFF303949);

            if (index < activeStage) {
                graphics.fill(x, top, right, top + 4, 0xFF78CBEA);
            } else if (index == activeStage) {
                int activeWidth = Math.max(1, Math.min(segmentWidth,
                        Math.round(segmentWidth * (progress - stageStart(index)) /
                                Math.max(0.001F, stageEnd(index) - stageStart(index)))));
                graphics.fill(x, top, x + activeWidth, top + 4, 0xFFB4EDFF);
            }
        }
    }

    private static void renderTerminalOverlay(
            GuiGraphicsExtractor graphics,
            Minecraft minecraft,
            TravelState current
    ) {
        long elapsed = Math.max(0L, clientTicks - current.phaseStartedAtClientTick());
        float progress = Math.min(1.0F, elapsed / (float) ARRIVAL_FADE_TICKS);
        int alpha = Math.max(0, Math.min(190,
                Math.round(190.0F * (1.0F - smoothstep(progress)))));
        if (alpha <= 0) {
            return;
        }
        graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), (alpha << 24) | 0x00040A16);

        boolean failed = "FAILED".equals(current.phase());
        Component title = Component.translatable(failed
                ? "hud.orbiscraft.ship.travel.failed_title"
                : "hud.orbiscraft.ship.travel.arrival_title");
        Component subtitle = Component.translatable(
                failed
                        ? "hud.orbiscraft.ship.travel.failed_subtitle"
                        : "hud.orbiscraft.ship.travel.arrival_subtitle",
                destinationLabel(current.destinationDimension())
        );

        int titleColor = failed ? 0xFFFFC2B8 : 0xFFFFFFFF;
        int subtitleColor = failed ? 0xFFFFDDD8 : 0xFFD4E7F2;
        int titleX = (graphics.guiWidth() - minecraft.font.width(title)) / 2;
        int subtitleX = (graphics.guiWidth() - minecraft.font.width(subtitle)) / 2;
        int centerY = graphics.guiHeight() / 2;
        graphics.text(minecraft.font, title, titleX, centerY - 9, titleColor, true);
        graphics.text(minecraft.font, subtitle, subtitleX, centerY + 7, subtitleColor, true);
    }

    private static void captureCamera(Minecraft minecraft) {
        if (capturedCameraEntity != null || minecraft.getCameraEntity() == null) {
            return;
        }
        capturedCameraEntity = minecraft.getCameraEntity();
        capturedCameraWasPlayer = capturedCameraEntity == minecraft.player;
    }

    private static void restoreCamera(Minecraft minecraft) {
        if (minecraft.player != null && capturedCameraWasPlayer) {
            if (minecraft.getCameraEntity() != minecraft.player) {
                minecraft.setCameraEntity(minecraft.player);
            }
        } else if (capturedCameraEntity != null && capturedCameraEntity.isAlive()
                && minecraft.getCameraEntity() != capturedCameraEntity) {
            minecraft.setCameraEntity(capturedCameraEntity);
        }
        capturedCameraEntity = null;
        capturedCameraWasPlayer = false;
    }

    private static void clear(Minecraft minecraft) {
        restoreCamera(minecraft);
        releaseDimensionSnapshot();
        state = TravelState.EMPTY;
    }

    private static boolean isVisibleInCurrentDimension(Minecraft minecraft, TravelState current) {
        if (current.phase().equals("ARRIVAL")) {
            return isInCurrentDimension(minecraft, current.destinationDimension());
        }
        return current.active()
                ? isInCurrentDimension(minecraft, current.sourceDimension())
                : isInCurrentDimension(minecraft, current.sourceDimension());
    }

    private static boolean isInCurrentDimension(Minecraft minecraft, String dimension) {
        return minecraft.level != null
                && !dimension.isBlank()
                && dimension.equals(minecraft.level.dimension().identifier().toString());
    }

    private static boolean isTerminal(String phase) {
        return phase.equals("ARRIVAL") || phase.equals("COMPLETE") || phase.equals("FAILED");
    }

    private static int stageForProgress(float progress) {
        if (progress < 0.15F) return 0;
        if (progress < 0.38F) return 1;
        if (progress < 0.63F) return 2;
        if (progress < 0.88F) return 3;
        return 4;
    }

    private static float stageStart(int stage) {
        return switch (stage) {
            case 0 -> 0.0F;
            case 1 -> 0.15F;
            case 2 -> 0.38F;
            case 3 -> 0.63F;
            default -> 0.88F;
        };
    }

    private static float stageEnd(int stage) {
        return switch (stage) {
            case 0 -> 0.15F;
            case 1 -> 0.38F;
            case 2 -> 0.63F;
            case 3 -> 0.88F;
            default -> 1.0F;
        };
    }

    private static String stageKey(int stage) {
        return "hud.orbiscraft.ship.travel.stage." + (char) ('a' + stage);
    }

    private static float smoothstep(float value) {
        float clamped = Math.max(0.0F, Math.min(1.0F, value));
        return clamped * clamped * (3.0F - 2.0F * clamped);
    }

    private static String destinationLabel(String dimension) {
        int separator = dimension.indexOf(':');
        String path = separator >= 0 ? dimension.substring(separator + 1) : dimension;
        return path.replace('_', ' ').toUpperCase(Locale.ROOT);
    }

    private record TravelState(
            boolean active,
            String phase,
            String sourceDimension,
            String destinationDimension,
            long elapsedTicks,
            long durationTicks,
            long receivedAtClientTick,
            long phaseStartedAtClientTick
    ) {
        private static final TravelState EMPTY = new TravelState(
                false, "IDLE", "", "", 0L, 0L, 0L, 0L
        );
    }
}
