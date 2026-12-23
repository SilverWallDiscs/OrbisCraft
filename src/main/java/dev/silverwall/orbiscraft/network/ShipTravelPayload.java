package dev.silverwall.orbiscraft.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server-authoritative progress for the interplanetary travel cinematic. */
public record ShipTravelPayload(
        boolean active,
        String sourceDimension,
        String destinationDimension,
        long elapsedTicks,
        long durationTicks
) implements CustomPacketPayload {
    public static final Type<ShipTravelPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_travel_v1")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, ShipTravelPayload> CODEC =
            StreamCodec.of(ShipTravelPayload::write, ShipTravelPayload::read);

    public ShipTravelPayload {
        sourceDimension = sourceDimension == null ? "" : sourceDimension;
        destinationDimension = destinationDimension == null ? "" : destinationDimension;
        elapsedTicks = Math.max(0L, elapsedTicks);
        durationTicks = Math.max(0L, durationTicks);
        if (durationTicks > 0L && elapsedTicks > durationTicks) {
            elapsedTicks = durationTicks;
        }
        if (active && (sourceDimension.isBlank() || destinationDimension.isBlank() || durationTicks < 1L)) {
            throw new IllegalArgumentException("Active ship travel payload has invalid dimensions or duration");
        }
    }

    private static void write(RegistryFriendlyByteBuf buffer, ShipTravelPayload payload) {
        buffer.writeBoolean(payload.active());
        buffer.writeUtf(payload.sourceDimension(), 128);
        buffer.writeUtf(payload.destinationDimension(), 128);
        buffer.writeVarLong(payload.elapsedTicks());
        buffer.writeVarLong(payload.durationTicks());
    }

    private static ShipTravelPayload read(RegistryFriendlyByteBuf buffer) {
        return new ShipTravelPayload(
                buffer.readBoolean(),
                buffer.readUtf(128),
                buffer.readUtf(128),
                buffer.readVarLong(),
                buffer.readVarLong()
        );
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
