package dev.silverwall.orbiscraft.block;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server-global durable journal for the non-destructive ascent preview.
 *
 * Progress is stored as elapsed ticks, checkpointed every second, and flushed
 * before server shutdown. It is deliberately independent from the world's
 * absolute game-time value so a restart cannot reset the animation to tick 0.
 */
public final class ShipAscentSavedData extends SavedData {
    private static final Codec<ShipAscentSavedData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("active", false).forGetter(data -> data.active),
            Codec.STRING.optionalFieldOf("source_dimension", "").forGetter(data -> data.sourceDimension),
            BlockPos.CODEC.optionalFieldOf("source_anchor", BlockPos.ZERO).forGetter(data -> data.sourceAnchor),
            // Kept for migration from 0.14.6 records.
            Codec.LONG.optionalFieldOf("start_game_time", 0L).forGetter(data -> data.startGameTime),
            Codec.INT.optionalFieldOf("duration_ticks", 0).forGetter(data -> data.durationTicks),
            Codec.INT.optionalFieldOf("ascent_height", 0).forGetter(data -> data.ascentHeight),
            Codec.STRING.optionalFieldOf("ship_fingerprint", "").forGetter(data -> data.shipFingerprint),
            Codec.LONG.optionalFieldOf("elapsed_ticks", 0L).forGetter(data -> data.elapsedTicks),
            Codec.STRING.listOf().optionalFieldOf("source_entity_ids", List.of())
                    .forGetter(data -> data.sourceEntityIds),
            Codec.BOOL.optionalFieldOf("tracked_entities_at_source", true)
                    .forGetter(data -> data.trackedEntitiesAtSource),
            Codec.BOOL.optionalFieldOf("orbital_transfer", false)
                    .forGetter(data -> data.orbitalTransfer),
            Codec.BOOL.optionalFieldOf("landing_prepared", false)
                    .forGetter(data -> data.landingPrepared)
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
    private long elapsedTicks;
    private List<String> sourceEntityIds;
    private boolean trackedEntitiesAtSource;
    private boolean orbitalTransfer;
    private boolean landingPrepared;

    // Runtime-only clock baseline. It is reset after every server start.
    private long lastProgressGameTime;
    private long lastCheckpointSecond;

    public ShipAscentSavedData() {
        this(false, "", BlockPos.ZERO, 0L, 0, 0, "", 0L, List.of(), true, false, false);
    }

    private ShipAscentSavedData(
            boolean active,
            String sourceDimension,
            BlockPos sourceAnchor,
            long startGameTime,
            int durationTicks,
            int ascentHeight,
            String shipFingerprint,
            long elapsedTicks,
            List<String> sourceEntityIds,
            boolean trackedEntitiesAtSource,
            boolean orbitalTransfer,
            boolean landingPrepared
    ) {
        this.active = active;
        this.sourceDimension = sourceDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.startGameTime = startGameTime;
        this.durationTicks = Math.max(0, durationTicks);
        this.ascentHeight = Math.max(0, ascentHeight);
        this.shipFingerprint = shipFingerprint;
        this.elapsedTicks = Math.max(0L, Math.min(elapsedTicks, Math.max(0, durationTicks)));
        this.sourceEntityIds = List.copyOf(sourceEntityIds);
        this.trackedEntitiesAtSource = trackedEntitiesAtSource;
        this.orbitalTransfer = orbitalTransfer;
        this.landingPrepared = landingPrepared;
        this.lastProgressGameTime = startGameTime;
        this.lastCheckpointSecond = this.elapsedTicks / 20L;
    }

    /**
     * In 26.1+ this state belongs to the server-global SavedDataStorage, not to
     * one dimension's data storage. Migrate an active 0.14.6 overworld record
     * once so an upgrade during an ascent does not discard it.
     */
    public static ShipAscentSavedData get(MinecraftServer server) {
        ShipAscentSavedData current = server.getDataStorage().computeIfAbsent(TYPE);
        if (!current.isActive()) {
            ShipAscentSavedData legacy = server.overworld().getDataStorage().computeIfAbsent(TYPE);
            if (legacy.isActive()) {
                current.copyFrom(legacy, server.overworld().getGameTime());
                server.getDataStorage().saveAndJoin();
                legacy.clear();
                server.overworld().getDataStorage().saveAndJoin();
            }
        }
        return current;
    }

    public boolean begin(
            String sourceDimension,
            BlockPos sourceAnchor,
            long startGameTime,
            int durationTicks,
            int ascentHeight,
            String shipFingerprint,
            List<UUID> sourceEntityIds
    ) {
        return begin(sourceDimension, sourceAnchor, startGameTime, durationTicks,
                ascentHeight, shipFingerprint, sourceEntityIds, false);
    }

    public boolean begin(
            String sourceDimension,
            BlockPos sourceAnchor,
            long startGameTime,
            int durationTicks,
            int ascentHeight,
            String shipFingerprint,
            List<UUID> sourceEntityIds,
            boolean orbitalTransfer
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
        this.elapsedTicks = 0L;
        this.sourceEntityIds = sourceEntityIds == null
                ? List.of()
                : sourceEntityIds.stream().map(UUID::toString).toList();
        this.trackedEntitiesAtSource = true;
        this.orbitalTransfer = orbitalTransfer;
        this.landingPrepared = false;
        this.lastProgressGameTime = startGameTime;
        this.lastCheckpointSecond = 0L;
        setDirty();
        return true;
    }

    /**
     * Rebase the runtime clock after startup without changing saved progress.
     * Old 0.14.6 records have no elapsed_ticks field, so derive their initial
     * progress once from the legacy start_game_time value.
     */
    public void resumeAt(long currentGameTime) {
        if (!active) {
            return;
        }

        if (elapsedTicks == 0L && startGameTime > 0L && currentGameTime >= startGameTime) {
            elapsedTicks = Math.min(durationTicks, currentGameTime - startGameTime);
        }
        lastProgressGameTime = currentGameTime;
        lastCheckpointSecond = elapsedTicks / 20L;
        setDirty();
    }

    /**
     * Advances the durable elapsed-tick counter. Returns true once per elapsed
     * second (and at completion), allowing the caller to flush a small journal
     * instead of relying on the game's less frequent autosave interval.
     */
    public boolean advance(long currentGameTime) {
        if (!active || durationTicks <= 0) {
            return false;
        }

        if (currentGameTime >= lastProgressGameTime) {
            long delta = currentGameTime - lastProgressGameTime;
            if (delta > 0L) {
                elapsedTicks = Math.min(durationTicks, elapsedTicks + delta);
            }
        }
        lastProgressGameTime = currentGameTime;

        long checkpointSecond = elapsedTicks / 20L;
        if (checkpointSecond > lastCheckpointSecond || elapsedTicks >= durationTicks) {
            lastCheckpointSecond = checkpointSecond;
            setDirty();
            return true;
        }
        return false;
    }

    public void forceCheckpoint() {
        if (active) {
            setDirty();
        }
    }

    private void copyFrom(ShipAscentSavedData source, long currentGameTime) {
        this.active = source.active;
        this.sourceDimension = source.sourceDimension;
        this.sourceAnchor = source.sourceAnchor.immutable();
        this.startGameTime = source.startGameTime;
        this.durationTicks = source.durationTicks;
        this.ascentHeight = source.ascentHeight;
        this.shipFingerprint = source.shipFingerprint;
        this.elapsedTicks = source.elapsedTicks;
        this.sourceEntityIds = List.copyOf(source.sourceEntityIds);
        this.trackedEntitiesAtSource = source.trackedEntitiesAtSource;
        this.orbitalTransfer = source.orbitalTransfer;
        this.landingPrepared = source.landingPrepared;
        if (this.elapsedTicks == 0L && this.startGameTime > 0L && currentGameTime >= this.startGameTime) {
            this.elapsedTicks = Math.min(this.durationTicks, currentGameTime - this.startGameTime);
        }
        this.lastProgressGameTime = currentGameTime;
        this.lastCheckpointSecond = this.elapsedTicks / 20L;
        setDirty();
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
        elapsedTicks = 0L;
        sourceEntityIds = List.of();
        trackedEntitiesAtSource = true;
        orbitalTransfer = false;
        landingPrepared = false;
        lastProgressGameTime = 0L;
        lastCheckpointSecond = 0L;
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

    public long elapsedTicks() {
        return elapsedTicks;
    }

    public List<UUID> sourceEntityIds() {
        List<UUID> ids = new ArrayList<>(sourceEntityIds.size());
        for (String id : sourceEntityIds) {
            try {
                ids.add(UUID.fromString(id));
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed IDs from an externally edited saved-data file.
            }
        }
        return List.copyOf(ids);
    }

    public boolean trackedEntitiesAtSource() {
        return trackedEntitiesAtSource;
    }

    public boolean orbitalTransfer() {
        return orbitalTransfer;
    }

    public boolean landingPrepared() {
        return landingPrepared;
    }

    public void markLandingPrepared() {
        if (!active || landingPrepared) {
            return;
        }
        landingPrepared = true;
        setDirty();
    }

    public void setTrackedEntitiesAtSource(boolean atSource) {
        if (trackedEntitiesAtSource == atSource) {
            return;
        }
        trackedEntitiesAtSource = atSource;
        setDirty();
    }

    public int progressPercent() {
        return durationTicks <= 0
                ? 0
                : (int) Math.min(100L, elapsedTicks * 100L / durationTicks);
    }
}
