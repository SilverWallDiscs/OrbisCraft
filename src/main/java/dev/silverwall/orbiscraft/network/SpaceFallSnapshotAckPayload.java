package dev.silverwall.orbiscraft.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Acknowledges that the client copied its final Space frame before rescue. */
public record SpaceFallSnapshotAckPayload() implements CustomPacketPayload {
    public static final Type<SpaceFallSnapshotAckPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "space_fall_snapshot_ack")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, SpaceFallSnapshotAckPayload> CODEC =
            StreamCodec.unit(new SpaceFallSnapshotAckPayload());

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
