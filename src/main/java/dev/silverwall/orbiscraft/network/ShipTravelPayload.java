package dev.silverwall.orbiscraft.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server-authoritative state for the interplanetary travel cinematic. */
public record ShipTravelPayload(
        boolean active,
        String sourceDimension,
        String destinationDimension,
        long elapsedTicks,
        long durationTicks,
        String phase
) implements CustomPacketPayload {
    public static final Type<ShipTravelPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_travel_v2")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, ShipTravelPayload> CODEC =
            StreamCodec.of(ShipTravelPayload::write, ShipTravelPayload::read);

    public ShipTravelPayload {
        sourceDimension = sourceDimension == null ? "" : sourceDimension;
        destinationDimension = destinationDimension == null ? "" : destinationDimension;
        phase = phase == null ? "IDLE" : phase.toUpperCase(java.util.Locale.ROOT);
        elapsedTicks = Math.max(0L, elapsedTicks);
        durationTicks = Math.max(0L, durationTicks);
        if (durationTicks > 0L && elapsedTicks > durationTicks) {
            elapsedTicks = durationTicks;
        }
        if (!phase.equals("IDLE") && !phase.equals("CINEMATIC")
                && !phase.equals("MATERIALIZING") && !phase.equals("ARRIVAL")
                && !phase.equals("COMPLETE") && !phase.equals("FAILED")) {
            throw new IllegalArgumentException("Unknown ship travel phase: " + phase);
        }
        if (active && (sourceDimension.isBlank() || destinationDimension.isBlank()
                || durationTicks < 1L
                || (!phase.equals("CINEMATIC") && !phase.equals("MATERIALIZING")))) {
            throw new IllegalArgumentException("Active ship travel payload has invalid state");
        }
        if (!active && phase.equals("IDLE") && (!sourceDimension.isEmpty() || !destinationDimension.isEmpty())) {
            // IDLE is a reset marker and deliberately does not retain world references.
            sourceDimension = "";
            destinationDimension = "";
        }
    }

    private static void write(RegistryFriendlyByteBuf buffer, ShipTravelPayload payload) {
        buffer.writeBoolean(payload.active());
        buffer.writeUtf(payload.sourceDimension(), 128);
        buffer.writeUtf(payload.destinationDimension(), 128);
        buffer.writeVarLong(payload.elapsedTicks());
        buffer.writeVarLong(payload.durationTicks());
        buffer.writeUtf(payload.phase(), 16);
    }

    private static ShipTravelPayload read(RegistryFriendlyByteBuf buffer) {
        return new ShipTravelPayload(
                buffer.readBoolean(),
                buffer.readUtf(128),
                buffer.readUtf(128),
                buffer.readVarLong(),
                buffer.readVarLong(),
                buffer.readUtf(16)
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
