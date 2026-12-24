package dev.silverwall.orbiscraft.network;

import dev.silverwall.orbiscraft.command.OrbisCraftCommands;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server-validated launch request from the pilot-seat ground display. */
public record PilotSeatLaunchPayload() implements CustomPacketPayload {
    public static final Type<PilotSeatLaunchPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "pilot_seat_launch_v1")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, PilotSeatLaunchPayload> CODEC =
            StreamCodec.unit(new PilotSeatLaunchPayload());

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE, (payload, context) ->
                OrbisCraftCommands.launchFromPilotSeat(context.player())
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
