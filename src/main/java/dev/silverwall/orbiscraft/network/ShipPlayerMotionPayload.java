package dev.silverwall.orbiscraft.network;

import dev.silverwall.orbiscraft.block.ShipCollisionManager;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Client-to-server synchronization for the local player's resolved contact
 * with the moving ship. The server validates that the player is still beside
 * the active ship surface before accepting motion and on-ground state.
 */
public record ShipPlayerMotionPayload(
        double velocityX,
        double velocityY,
        double velocityZ,
        boolean onGround
) implements CustomPacketPayload {
    public static final Type<ShipPlayerMotionPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_player_motion")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, ShipPlayerMotionPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.DOUBLE, ShipPlayerMotionPayload::velocityX,
                    ByteBufCodecs.DOUBLE, ShipPlayerMotionPayload::velocityY,
                    ByteBufCodecs.DOUBLE, ShipPlayerMotionPayload::velocityZ,
                    ByteBufCodecs.BOOL, ShipPlayerMotionPayload::onGround,
                    ShipPlayerMotionPayload::new
            );

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE, (payload, context) ->
                ShipCollisionManager.applyClientMotion(context.player(), payload)
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
