package dev.silverwall.orbiscraft.client;

import java.util.Locale;

import dev.silverwall.orbiscraft.network.ShipTravelPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Client presentation for the server-clocked travel cinematic. */
public final class ShipTravelClient {
    private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath(
            "orbiscraft", "ship_travel"
    );

    private static volatile TravelState state = TravelState.EMPTY;
    private static long clientTicks;

    private ShipTravelClient() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!client.isPaused()) {
                clientTicks++;
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(ShipTravelPayload.TYPE, (payload, context) ->
                Minecraft.getInstance().execute(() -> apply(payload))
        );

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            state = TravelState.EMPTY;
            clientTicks = 0L;
        });

        HudElementRegistry.addLast(HUD_ID, ShipTravelClient::render);
    }

    private static void apply(ShipTravelPayload payload) {
        if (payload == null || !payload.active()) {
            state = TravelState.EMPTY;
            return;
        }
        state = new TravelState(
                true,
                payload.sourceDimension(),
                payload.destinationDimension(),
                payload.elapsedTicks(),
                payload.durationTicks(),
                clientTicks
        );
    }

    /** True while the current client world is the active trip's source dimension. */
    public static boolean isActiveInCurrentDimension(Minecraft minecraft) {
        return isVisibleInCurrentDimension(minecraft, state);
    }

    /** Smooth progress between the once-per-second authoritative server snapshots. */
    public static float progress(Minecraft minecraft, float partialTick) {
        TravelState current = state;
        if (!isVisibleInCurrentDimension(minecraft, current) || current.durationTicks() <= 0L) {
            return 0.0F;
        }

        double estimatedElapsed = current.elapsedTicks()
                + Math.max(0L, clientTicks - current.receivedAtClientTick())
                + Math.max(0.0F, Math.min(1.0F, partialTick));
        return (float) Math.min(1.0, estimatedElapsed / current.durationTicks());
    }

    private static void render(GuiGraphicsExtractor graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        TravelState current = state;
        if (!isVisibleInCurrentDimension(minecraft, current) || minecraft.player == null) {
            return;
        }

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

        String destination = destinationLabel(current.destinationDimension());
        Component title = Component.translatable(
                "hud.orbiscraft.ship.travel.destination", destination
        );
        Component subtitle = Component.translatable(
                "hud.orbiscraft.ship.travel.remaining", time
        );

        int panelWidth = Math.max(204, Math.max(minecraft.font.width(title), minecraft.font.width(subtitle)) + 24);
        int panelHeight = 43;
        int left = (graphics.guiWidth() - panelWidth) / 2;
        int top = 12;
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xC0101420);
        graphics.fill(left, top, left + panelWidth, top + 2, 0xFF6FC5E8);
        graphics.text(minecraft.font, title, left + 12, top + 7, 0xFFFFFFFF, true);
        graphics.text(minecraft.font, subtitle, left + 12, top + 20, 0xFFE0E8F0, true);

        int barLeft = left + 12;
        int barTop = top + 34;
        int barWidth = panelWidth - 24;
        graphics.fill(barLeft, barTop, barLeft + barWidth, barTop + 3, 0xFF303949);
        int filled = Math.max(0, Math.min(barWidth, Math.round(barWidth * progress)));
        if (filled > 0) {
            graphics.fill(barLeft, barTop, barLeft + filled, barTop + 3, 0xFF78CBEA);
        }
    }

    private static boolean isVisibleInCurrentDimension(Minecraft minecraft, TravelState current) {
        return current.active()
                && minecraft.level != null
                && current.sourceDimension().equals(
                        minecraft.level.dimension().identifier().toString()
                );
    }

    private static String destinationLabel(String dimension) {
        int separator = dimension.indexOf(':');
        String path = separator >= 0 ? dimension.substring(separator + 1) : dimension;
        return path.replace('_', ' ').toUpperCase(Locale.ROOT);
    }

    private record TravelState(
            boolean active,
            String sourceDimension,
            String destinationDimension,
            long elapsedTicks,
            long durationTicks,
            long receivedAtClientTick
    ) {
        private static final TravelState EMPTY = new TravelState(false, "", "", 0L, 0L, 0L);
    }
}
