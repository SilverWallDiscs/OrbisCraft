package dev.silverwall.orbiscraft.block;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Durable journal for the non-destructive ascent preview.
 *
 * The source ship remains untouched until the final materialization tick. By
 * persisting only its location, clock, destination offset, and a full snapshot
 * fingerprint, the preview can be reconstructed safely after a restart.
 */
public final class ShipAscentSavedData extends SavedData {
    private static final Codec<ShipAscentSavedData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("active", false).forGetter(data -> data.active),
            Codec.STRING.optionalFieldOf("source_dimension", "").forGetter(data -> data.sourceDimension),
            BlockPos.CODEC.optionalFieldOf("source_anchor", BlockPos.ZERO).forGetter(data -> data.sourceAnchor),
            Codec.LONG.optionalFieldOf("start_game_time", 0L).forGetter(data -> data.startGameTime),
            Codec.INT.optionalFieldOf("duration_ticks", 0).forGetter(data -> data.durationTicks),
            Codec.INT.optionalFieldOf("ascent_height", 0).forGetter(data -> data.ascentHeight),
            Codec.STRING.optionalFieldOf("ship_fingerprint", "").forGetter(data -> data.shipFingerprint)
    ).apply(instance, ShipAscentSavedData::new));

    private static final SavedDataType<ShipAscentSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_ascent"),
            ShipAscentSavedData::new,
            CODEC,
            null
    );

    private boolean active;
    private String sourceDimension;
    private BlockPos sourceAnchor;
    private long startGameTime;
    private int durationTicks;
    private int ascentHeight;
    private String shipFingerprint;

    public ShipAscentSavedData() {
        this(false, "", BlockPos.ZERO, 0L, 0, 0, "");
    }

    private ShipAscentSavedData(
            boolean active,
            String sourceDimension,
            BlockPos sourceAnchor,
            long startGameTime,
            int durationTicks,
            int ascentHeight,
            String shipFingerprint
    ) {
        this.active = active;
        this.sourceDimension = sourceDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.startGameTime = startGameTime;
        this.durationTicks = Math.max(0, durationTicks);
        this.ascentHeight = Math.max(0, ascentHeight);
        this.shipFingerprint = shipFingerprint;
    }

    public static ShipAscentSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean begin(
            String sourceDimension,
            BlockPos sourceAnchor,
            long startGameTime,
            int durationTicks,
            int ascentHeight,
            String shipFingerprint
    ) {
        if (active || sourceDimension == null || sourceDimension.isBlank()
                || durationTicks < 20 || ascentHeight <= 0
                || shipFingerprint == null || shipFingerprint.isBlank()) {
            return false;
        }

        this.active = true;
        this.sourceDimension = sourceDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.startGameTime = startGameTime;
        this.durationTicks = durationTicks;
        this.ascentHeight = ascentHeight;
        this.shipFingerprint = shipFingerprint;
        setDirty();
        return true;
    }

    public void clear() {
        if (!active && sourceDimension.isEmpty() && shipFingerprint.isEmpty()) {
            return;
        }
        active = false;
        sourceDimension = "";
        sourceAnchor = BlockPos.ZERO;
        startGameTime = 0L;
        durationTicks = 0;
        ascentHeight = 0;
        shipFingerprint = "";
        setDirty();
    }

    public boolean isActive() {
        return active;
    }

    public String sourceDimension() {
        return sourceDimension;
    }

    public BlockPos sourceAnchor() {
        return sourceAnchor;
    }

    public long startGameTime() {
        return startGameTime;
    }

    public int durationTicks() {
        return durationTicks;
    }

    public int ascentHeight() {
        return ascentHeight;
    }

    public String shipFingerprint() {
        return shipFingerprint;
    }
}
