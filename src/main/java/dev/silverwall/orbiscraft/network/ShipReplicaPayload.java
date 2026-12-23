package dev.silverwall.orbiscraft.network;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server-to-client visual snapshot for a connected ship.
 * Entity UUIDs refer to the real source entities; clients render them at the
 * replica offset without spawning or duplicating them.
 */
public record ShipReplicaPayload(
        boolean active,
        String dimension,
        BlockPos anchor,
        List<BlockEntry> blocks,
        List<UUID> entities,
        boolean ascentActive,
        long ascentStartGameTime,
        int ascentDurationTicks,
        double ascentHeight
) implements CustomPacketPayload {
    private static final int MAX_BLOCKS = 4_096;
    private static final int MAX_ENTITIES = 512;

    // v3 adds the server clock and vertical ascent parameters.
    public static final Type<ShipReplicaPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_replica_v3")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, ShipReplicaPayload> CODEC =
            StreamCodec.of(ShipReplicaPayload::write, ShipReplicaPayload::read);

    public ShipReplicaPayload {
        dimension = dimension == null ? "" : dimension;
        anchor = anchor == null ? BlockPos.ZERO : anchor.immutable();
        blocks = List.copyOf(blocks == null ? List.of() : blocks);
        entities = List.copyOf(entities == null ? List.of() : entities);
        if (blocks.size() > MAX_BLOCKS) {
            throw new IllegalArgumentException("Ship replica exceeds " + MAX_BLOCKS + " blocks");
        }
        if (entities.size() > MAX_ENTITIES) {
            throw new IllegalArgumentException("Ship replica exceeds " + MAX_ENTITIES + " entities");
        }
        if (ascentActive && (ascentDurationTicks <= 0
                || !Double.isFinite(ascentHeight)
                || ascentHeight <= 0.0)) {
            throw new IllegalArgumentException("Invalid ship ascent parameters");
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

        buffer.writeVarInt(payload.entities().size());
        for (UUID entityId : payload.entities()) {
            buffer.writeLong(entityId.getMostSignificantBits());
            buffer.writeLong(entityId.getLeastSignificantBits());
        }

        buffer.writeBoolean(payload.ascentActive());
        buffer.writeLong(payload.ascentStartGameTime());
        buffer.writeVarInt(payload.ascentDurationTicks());
        buffer.writeDouble(payload.ascentHeight());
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

        int entityCount = buffer.readVarInt();
        if (entityCount < 0 || entityCount > MAX_ENTITIES) {
            throw new IllegalArgumentException("Invalid ship replica entity count: " + entityCount);
        }
        List<UUID> entities = new ArrayList<>(entityCount);
        for (int index = 0; index < entityCount; index++) {
            entities.add(new UUID(buffer.readLong(), buffer.readLong()));
        }

        boolean ascentActive = buffer.readBoolean();
        long ascentStartGameTime = buffer.readLong();
        int ascentDurationTicks = buffer.readVarInt();
        double ascentHeight = buffer.readDouble();
        return new ShipReplicaPayload(
                active, dimension, anchor, blocks, entities,
                ascentActive, ascentStartGameTime, ascentDurationTicks, ascentHeight
        );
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
