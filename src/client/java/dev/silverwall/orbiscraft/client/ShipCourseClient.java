package dev.silverwall.orbiscraft.client;

import dev.silverwall.orbiscraft.network.ShipCoursePayload;
import dev.silverwall.orbiscraft.network.ShipDestinationPayload;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import dev.silverwall.orbiscraft.space.OrbitalModel;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

/** Copia en el cliente del rumbo de la nave. */
public final class ShipCourseClient {
    private static OrbitalModel.Course course = OrbitalModel.Course.HOME;

    private ShipCourseClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(ShipCoursePayload.TYPE, (payload, context) ->
                Minecraft.getInstance().execute(() -> course = payload.course()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
                course = OrbitalModel.Course.HOME);
    }

    /** Fuera de la dimensión Espacio el cielo siempre es el de la órbita terrestre. */
    public static OrbitalModel.Course course(Minecraft minecraft) {
        return minecraft.level != null && minecraft.level.dimension().equals(ModDimensions.SPACE)
                ? course : OrbitalModel.Course.HOME;
    }

    public static void travel(OrbitalModel.Place place) {
        if (ClientPlayNetworking.canSend(ShipDestinationPayload.TYPE)) {
            ClientPlayNetworking.send(new ShipDestinationPayload(place));
        }
    }
}
