package dev.silverwall.orbiscraft.client;

import dev.silverwall.orbiscraft.network.PilotSeatMapPayload;
import dev.silverwall.orbiscraft.network.PilotSeatLaunchPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

/** Opens the interactive orbital map only for the server-authorized seated player. */
public final class PilotSeatMapClient {
    private static PilotSeatMapPayload activeMap;

    private PilotSeatMapClient() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (activeMap != null && (client.player == null || !client.player.isPassenger())) {
                activeMap = null;
                if (client.gui.screen() instanceof PilotSeatMapScreen) {
                    client.gui.setScreen(null);
                }
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(PilotSeatMapPayload.TYPE, (payload, context) ->
                Minecraft.getInstance().execute(() -> {
                    Minecraft minecraft = Minecraft.getInstance();
                    if (minecraft.player == null || !minecraft.player.isPassenger()) {
                        return;
                    }
                    activeMap = payload;
                    minecraft.setScreenAndShow(new PilotSeatMapScreen(payload));
                })
        );

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            activeMap = null;
            if (client.gui.screen() instanceof PilotSeatMapScreen) {
                client.gui.setScreen(null);
            }
        });
    }

    public static void launchFromSeat() {
        if (!ClientPlayNetworking.canSend(PilotSeatLaunchPayload.TYPE)) {
            return;
        }
        ClientPlayNetworking.send(new PilotSeatLaunchPayload());
        activeMap = null;
        Minecraft.getInstance().gui.setScreen(null);
    }

    static void screenClosed() {
        // Closing with Escape hides the display but leaves the player seated.
        // Movement and Shift dismounting are available again after the screen closes.
    }
}
