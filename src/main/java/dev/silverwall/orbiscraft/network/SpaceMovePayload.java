package dev.silverwall.orbiscraft.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server-authoritative pose transition for one celestial billboard. */
public record SpaceMovePayload(
        String body,
        float fromYaw,
        float fromPitch,
        float fromSize,
        float fromSpin,
        float targetYaw,
        float targetPitch,
        float targetSize,
        float targetSpin,
        long durationTicks,
        long elapsedTicks
) implements CustomPacketPayload {
    public static final Type<SpaceMovePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "space_move_v1")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, SpaceMovePayload> CODEC =
            StreamCodec.of(SpaceMovePayload::write, SpaceMovePayload::read);

    public SpaceMovePayload {
        body = body == null ? "" : body;
        if (body.length() > 16) {
            throw new IllegalArgumentException("Celestial body name is too long");
        }
        durationTicks = Math.max(0L, durationTicks);
        elapsedTicks = Math.max(0L, Math.min(elapsedTicks, durationTicks));
        if (!Float.isFinite(fromYaw) || !Float.isFinite(fromPitch)
                || !Float.isFinite(fromSize) || !Float.isFinite(fromSpin)
                || !Float.isFinite(targetYaw) || !Float.isFinite(targetPitch)
                || !Float.isFinite(targetSize) || !Float.isFinite(targetSpin)
                || fromSize <= 0.0F || targetSize <= 0.0F) {
            throw new IllegalArgumentException("Invalid celestial pose");
        }
    }

    private static void write(RegistryFriendlyByteBuf buffer, SpaceMovePayload payload) {
        buffer.writeUtf(payload.body(), 16);
        buffer.writeFloat(payload.fromYaw());
        buffer.writeFloat(payload.fromPitch());
        buffer.writeFloat(payload.fromSize());
        buffer.writeFloat(payload.fromSpin());
        buffer.writeFloat(payload.targetYaw());
        buffer.writeFloat(payload.targetPitch());
        buffer.writeFloat(payload.targetSize());
        buffer.writeFloat(payload.targetSpin());
        buffer.writeVarLong(payload.durationTicks());
        buffer.writeVarLong(payload.elapsedTicks());
    }

    private static SpaceMovePayload read(RegistryFriendlyByteBuf buffer) {
        return new SpaceMovePayload(
                buffer.readUtf(16),
                buffer.readFloat(),
                buffer.readFloat(),
                buffer.readFloat(),
                buffer.readFloat(),
                buffer.readFloat(),
                buffer.readFloat(),
                buffer.readFloat(),
                buffer.readFloat(),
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
