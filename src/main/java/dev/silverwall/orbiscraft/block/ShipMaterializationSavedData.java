package dev.silverwall.orbiscraft.block;

import java.util.List;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Durable write-ahead journal for the final ship materialization.
 *
 * The source is never removed until the destination blocks, block entities and
 * cloned entity trees have been written and flushed. Earlier phases are safe to
 * roll back because the original ship is still intact.
 */
public final class ShipMaterializationSavedData extends SavedData {
    private static final Codec<List<UUID>> UUID_LIST_CODEC = Codec.STRING.listOf().xmap(
            values -> values.stream().map(UUID::fromString).toList(),
            values -> values.stream().map(UUID::toString).toList()
    );

    private static final Codec<ShipMaterializationSavedData> CODEC = RecordCodecBuilder.create(instance ->
            instance.group(
                    Codec.BOOL.optionalFieldOf("active", false).forGetter(data -> data.active),
                    Codec.STRING.optionalFieldOf("phase", "IDLE").forGetter(data -> data.phase),
                    Codec.STRING.optionalFieldOf("source_dimension", "").forGetter(data -> data.sourceDimension),
                    Codec.STRING.optionalFieldOf("destination_dimension", "").forGetter(data -> data.destinationDimension),
                    BlockPos.CODEC.optionalFieldOf("source_anchor", BlockPos.ZERO).forGetter(data -> data.sourceAnchor),
                    BlockPos.CODEC.optionalFieldOf("destination_anchor", BlockPos.ZERO).forGetter(data -> data.destinationAnchor),
                    BlockPos.CODEC.listOf().optionalFieldOf("relative_positions", List.<BlockPos>of())
                            .forGetter(data -> data.relativePositions),
                    BlockPos.CODEC.listOf().optionalFieldOf("relative_entity_positions", List.<BlockPos>of())
                            .forGetter(data -> data.relativeEntityPositions),
                    Codec.STRING.listOf().optionalFieldOf("state_keys", List.<String>of())
                            .forGetter(data -> data.stateKeys),
                    UUID_LIST_CODEC.optionalFieldOf("source_entity_ids", List.<UUID>of())
                            .forGetter(data -> data.sourceEntityIds),
                    UUID_LIST_CODEC.optionalFieldOf("destination_entity_ids", List.<UUID>of())
                            .forGetter(data -> data.destinationEntityIds),
                    Codec.STRING.optionalFieldOf("block_fingerprint", "").forGetter(data -> data.blockFingerprint),
                    Codec.INT.optionalFieldOf("block_entity_count", 0).forGetter(data -> data.blockEntityCount),
                    Codec.INT.optionalFieldOf("entity_count", 0).forGetter(data -> data.entityCount)
            ).apply(instance, ShipMaterializationSavedData::new)
    );

    private static final SavedDataType<ShipMaterializationSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_materialization"),
            ShipMaterializationSavedData::new,
            CODEC,
            null
    );

    private boolean active;
    private String phase;
    private String sourceDimension;
    private String destinationDimension;
    private BlockPos sourceAnchor;
    private BlockPos destinationAnchor;
    private List<BlockPos> relativePositions;
    private List<BlockPos> relativeEntityPositions;
    private List<String> stateKeys;
    private List<UUID> sourceEntityIds;
    private List<UUID> destinationEntityIds;
    private String blockFingerprint;
    private int blockEntityCount;
    private int entityCount;

    public ShipMaterializationSavedData() {
        this(false, "IDLE", "", "", BlockPos.ZERO, BlockPos.ZERO, List.of(), List.of(), List.of(),
                List.of(), List.of(), "", 0, 0);
    }

    private ShipMaterializationSavedData(
            boolean active,
            String phase,
            String sourceDimension,
            String destinationDimension,
            BlockPos sourceAnchor,
            BlockPos destinationAnchor,
            List<BlockPos> relativePositions,
            List<BlockPos> relativeEntityPositions,
            List<String> stateKeys,
            List<UUID> sourceEntityIds,
            List<UUID> destinationEntityIds,
            String blockFingerprint,
            int blockEntityCount,
            int entityCount
    ) {
        this.active = active;
        this.phase = phase;
        this.sourceDimension = sourceDimension;
        this.destinationDimension = destinationDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.destinationAnchor = destinationAnchor.immutable();
        this.relativePositions = relativePositions.stream().map(BlockPos::immutable).toList();
        this.relativeEntityPositions = relativeEntityPositions.stream().map(BlockPos::immutable).toList();
        this.stateKeys = List.copyOf(stateKeys);
        this.sourceEntityIds = List.copyOf(sourceEntityIds);
        this.destinationEntityIds = List.copyOf(destinationEntityIds);
        this.blockFingerprint = blockFingerprint;
        this.blockEntityCount = Math.max(0, blockEntityCount);
        this.entityCount = Math.max(0, entityCount);
    }

    public static ShipMaterializationSavedData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean begin(
            String sourceDimension,
            BlockPos sourceAnchor,
            BlockPos destinationAnchor,
            List<BlockPos> relativePositions,
            List<String> stateKeys,
            List<UUID> sourceEntityIds,
            String blockFingerprint,
            int blockEntityCount,
            int entityCount
    ) {
        return begin(sourceDimension, sourceDimension, sourceAnchor, destinationAnchor,
                relativePositions, List.of(), stateKeys, sourceEntityIds, blockFingerprint, blockEntityCount, entityCount);
    }

    public boolean begin(
            String sourceDimension,
            String destinationDimension,
            BlockPos sourceAnchor,
            BlockPos destinationAnchor,
            List<BlockPos> relativePositions,
            List<String> stateKeys,
            List<UUID> sourceEntityIds,
            String blockFingerprint,
            int blockEntityCount,
            int entityCount
    ) {
        return begin(sourceDimension, destinationDimension, sourceAnchor, destinationAnchor,
                relativePositions, List.of(), stateKeys, sourceEntityIds, blockFingerprint,
                blockEntityCount, entityCount);
    }

    public boolean begin(
            String sourceDimension,
            String destinationDimension,
            BlockPos sourceAnchor,
            BlockPos destinationAnchor,
            List<BlockPos> relativePositions,
            List<BlockPos> relativeEntityPositions,
            List<String> stateKeys,
            List<UUID> sourceEntityIds,
            String blockFingerprint,
            int blockEntityCount,
            int entityCount
    ) {
        if (active || relativePositions.isEmpty() || relativePositions.size() != stateKeys.size()
                || sourceDimension == null || sourceDimension.isBlank()
                || destinationDimension == null || destinationDimension.isBlank()
                || blockFingerprint == null || blockFingerprint.isBlank()) {
            return false;
        }

        this.active = true;
        this.phase = "COPYING_BLOCKS";
        this.sourceDimension = sourceDimension;
        this.destinationDimension = destinationDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.destinationAnchor = destinationAnchor.immutable();
        this.relativePositions = relativePositions.stream().map(BlockPos::immutable).toList();
        this.relativeEntityPositions = relativeEntityPositions.stream().map(BlockPos::immutable).toList();
        this.stateKeys = List.copyOf(stateKeys);
        this.sourceEntityIds = List.copyOf(sourceEntityIds);
        this.destinationEntityIds = List.of();
        this.blockFingerprint = blockFingerprint;
        this.blockEntityCount = Math.max(0, blockEntityCount);
        this.entityCount = Math.max(0, entityCount);
        setDirty();
        return true;
    }

    public void beginCloningEntities(List<UUID> destinationEntityIds) {
        if (!active) {
            return;
        }
        this.phase = "CLONING_ENTITIES";
        this.destinationEntityIds = List.copyOf(destinationEntityIds);
        setDirty();
    }

    public void markCommitting() {
        if (!active) {
            return;
        }
        this.phase = "COMMITTING_SOURCE_REMOVAL";
        setDirty();
    }

    public void clear() {
        active = false;
        phase = "IDLE";
        sourceDimension = "";
        destinationDimension = "";
        sourceAnchor = BlockPos.ZERO;
        destinationAnchor = BlockPos.ZERO;
        relativePositions = List.of();
        relativeEntityPositions = List.of();
        stateKeys = List.of();
        sourceEntityIds = List.of();
        destinationEntityIds = List.of();
        blockFingerprint = "";
        blockEntityCount = 0;
        entityCount = 0;
        setDirty();
    }

    public boolean isActive() { return active; }
    public String phase() { return phase; }
    public String sourceDimension() { return sourceDimension; }
    public String destinationDimension() { return destinationDimension; }
    public BlockPos sourceAnchor() { return sourceAnchor; }
    public BlockPos destinationAnchor() { return destinationAnchor; }
    public List<BlockPos> relativePositions() { return relativePositions; }
    public List<BlockPos> relativeEntityPositions() { return relativeEntityPositions; }
    public List<String> stateKeys() { return stateKeys; }
    public List<UUID> sourceEntityIds() { return sourceEntityIds; }
    public List<UUID> destinationEntityIds() { return destinationEntityIds; }
    public String blockFingerprint() { return blockFingerprint; }
    public int blockCount() { return relativePositions.size(); }
    public int blockEntityCount() { return blockEntityCount; }
    public int entityCount() { return entityCount; }
}
