package dev.silverwall.orbiscraft.network;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server-to-client immutable snapshot of a ship's connected block states.
 * The registry stream codec preserves each block's complete state properties.
 */
public record ShipReplicaPayload(
        boolean active,
        String dimension,
        BlockPos anchor,
        List<BlockEntry> blocks
) implements CustomPacketPayload {
    private static final int MAX_BLOCKS = 4_096;

    public static final Type<ShipReplicaPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_replica")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, ShipReplicaPayload> CODEC =
            StreamCodec.of(ShipReplicaPayload::write, ShipReplicaPayload::read);

    public ShipReplicaPayload {
        dimension = dimension == null ? "" : dimension;
        anchor = anchor == null ? BlockPos.ZERO : anchor.immutable();
        blocks = List.copyOf(blocks == null ? List.of() : blocks);
        if (blocks.size() > MAX_BLOCKS) {
            throw new IllegalArgumentException("Ship replica exceeds " + MAX_BLOCKS + " blocks");
        }
    }

    private static void write(RegistryFriendlyByteBuf buffer, ShipReplicaPayload payload) {
        buffer.writeBoolean(payload.active());
        buffer.writeUtf(payload.dimension(), 128);
        buffer.writeBlockPos(payload.anchor());
        buffer.writeVarInt(payload.blocks().size());
        for (BlockEntry block : payload.blocks()) {
            buffer.writeBlockPos(block.relativePos());
            Block.BLOCK_STATE_REGISTRY_STREAM_CODEC.encode(buffer, block.state());
        }
    }

    private static ShipReplicaPayload read(RegistryFriendlyByteBuf buffer) {
        boolean active = buffer.readBoolean();
        String dimension = buffer.readUtf(128);
        BlockPos anchor = buffer.readBlockPos();
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_BLOCKS) {
            throw new IllegalArgumentException("Invalid ship replica block count: " + count);
        }

        List<BlockEntry> blocks = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            BlockPos relativePos = buffer.readBlockPos();
            BlockState state = Block.BLOCK_STATE_REGISTRY_STREAM_CODEC.decode(buffer);
            blocks.add(new BlockEntry(relativePos, state));
        }
        return new ShipReplicaPayload(active, dimension, anchor, blocks);
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record BlockEntry(BlockPos relativePos, BlockState state) {
        public BlockEntry {
            relativePos = relativePos.immutable();
        }
    }
}
