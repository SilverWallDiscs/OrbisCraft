package dev.silverwall.orbiscraft.network;

import dev.silverwall.orbiscraft.space.OrbitalModel;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Destino que el piloto ha marcado en el mapa; el servidor lo valida. */
public record ShipDestinationPayload(OrbitalModel.Place place) implements CustomPacketPayload {
    public static final Type<ShipDestinationPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_destination_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ShipDestinationPayload> CODEC =
            StreamCodec.of(
                    (buffer, payload) -> ShipCoursePayload.writePlace(buffer, payload.place()),
                    buffer -> new ShipDestinationPayload(ShipCoursePayload.readPlace(buffer)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
