package dev.silverwall.orbiscraft.block;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * World-persistent travel journal shared by every dimension.
 *
 * The active timer is based on overworld game time, so it pauses while the
 * server is stopped and resumes from the same elapsed tick after the next load.
 */
public final class ShipTravelSavedData extends SavedData {
    private static final Codec<ShipTravelSavedData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("has_record", false).forGetter(data -> data.hasRecord),
            Codec.BOOL.optionalFieldOf("active", false).forGetter(data -> data.active),
            Codec.STRING.optionalFieldOf("phase", "IDLE").forGetter(data -> data.phase),
            Codec.STRING.optionalFieldOf("source_dimension", "").forGetter(data -> data.sourceDimension),
            BlockPos.CODEC.optionalFieldOf("source_anchor", BlockPos.ZERO).forGetter(data -> data.sourceAnchor),
            Codec.STRING.optionalFieldOf("destination_dimension", "").forGetter(data -> data.destinationDimension),
            BlockPos.CODEC.optionalFieldOf("destination_anchor", BlockPos.ZERO).forGetter(data -> data.destinationAnchor),
            Codec.LONG.optionalFieldOf("start_game_time", 0L).forGetter(data -> data.startGameTime),
            Codec.LONG.optionalFieldOf("elapsed_ticks", 0L).forGetter(data -> data.elapsedTicks),
            Codec.LONG.optionalFieldOf("duration_ticks", 0L).forGetter(data -> data.durationTicks)
    ).apply(instance, ShipTravelSavedData::new));

    private static final SavedDataType<ShipTravelSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_travel"),
            ShipTravelSavedData::new,
            CODEC,
            null
    );

    private boolean hasRecord;
    private boolean active;
    private String phase;
    private String sourceDimension;
    private BlockPos sourceAnchor;
    private String destinationDimension;
    private BlockPos destinationAnchor;
    private long startGameTime;
    private long elapsedTicks;
    private long durationTicks;
    private long lastCheckpointSecond;

    public ShipTravelSavedData() {
        this(false, false, "IDLE", "", BlockPos.ZERO, "", BlockPos.ZERO, 0L, 0L, 0L);
    }

    private ShipTravelSavedData(
            boolean hasRecord,
            boolean active,
            String phase,
            String sourceDimension,
            BlockPos sourceAnchor,
            String destinationDimension,
            BlockPos destinationAnchor,
            long startGameTime,
            long elapsedTicks,
            long durationTicks
    ) {
        this.hasRecord = hasRecord;
        this.active = active;
        this.phase = phase;
        this.sourceDimension = sourceDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.destinationDimension = destinationDimension;
        this.destinationAnchor = destinationAnchor.immutable();
        this.startGameTime = startGameTime;
        this.elapsedTicks = Math.max(0L, elapsedTicks);
        this.durationTicks = Math.max(0L, durationTicks);
        this.lastCheckpointSecond = this.elapsedTicks / 20L;
    }

    public static ShipTravelSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    /**
     * Starts an operator-only simulated trip used to verify save/recovery.
     * Actual ship movement and the launch cinematic will call this same
     * persistent record from the ship controller in a later roadmap phase.
     */
    public boolean beginSimulation(
            String sourceDimension,
            BlockPos sourceAnchor,
            String destinationDimension,
            BlockPos destinationAnchor,
            long durationTicks,
            long currentGameTime
    ) {
        if (active || durationTicks < 20L) {
            return false;
        }

        this.hasRecord = true;
        this.active = true;
        this.phase = "SIMULATION";
        this.sourceDimension = sourceDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.destinationDimension = destinationDimension;
        this.destinationAnchor = destinationAnchor.immutable();
        this.startGameTime = currentGameTime;
        this.elapsedTicks = 0L;
        this.durationTicks = durationTicks;
        this.lastCheckpointSecond = -1L;
        setDirty();
        return true;
    }

    public void clear() {
        this.hasRecord = false;
        this.active = false;
        this.phase = "IDLE";
        this.sourceDimension = "";
        this.sourceAnchor = BlockPos.ZERO;
        this.destinationDimension = "";
        this.destinationAnchor = BlockPos.ZERO;
        this.startGameTime = 0L;
        this.elapsedTicks = 0L;
        this.durationTicks = 0L;
        this.lastCheckpointSecond = 0L;
        setDirty();
    }

    private void tick(MinecraftServer server) {
        if (!hasRecord || !active || durationTicks <= 0L) {
            return;
        }

        long currentElapsed = Math.max(0L, server.overworld().getGameTime() - startGameTime);
        currentElapsed = Math.min(currentElapsed, durationTicks);
        boolean completed = currentElapsed >= durationTicks;
        boolean elapsedChanged = currentElapsed != elapsedTicks;

        if (elapsedChanged) {
            elapsedTicks = currentElapsed;
        }

        long currentSecond = elapsedTicks / 20L;
        if (elapsedChanged && currentSecond != lastCheckpointSecond) {
            lastCheckpointSecond = currentSecond;
            setDirty();
        }

        if (completed && active) {
            active = false;
            phase = "COMPLETE";
            setDirty();
        }
    }

    public boolean hasRecord() {
        return hasRecord;
    }

    public boolean isActive() {
        return active;
    }

    public String getPhase() {
        return phase;
    }

    public String getSourceDimension() {
        return sourceDimension;
    }

    public BlockPos getSourceAnchor() {
        return sourceAnchor;
    }

    public String getDestinationDimension() {
        return destinationDimension;
    }

    public BlockPos getDestinationAnchor() {
        return destinationAnchor;
    }

    public long getElapsedTicks() {
        return elapsedTicks;
    }

    public long getDurationTicks() {
        return durationTicks;
    }

    public long getElapsedSeconds() {
        return elapsedTicks / 20L;
    }

    public long getDurationSeconds() {
        return durationTicks / 20L;
    }

    public int getProgressPercent() {
        if (durationTicks <= 0L) {
            return 0;
        }
        return (int) Math.min(100L, elapsedTicks * 100L / durationTicks);
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> get(server).tick(server));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ShipTravelSavedData data = get(server);
            if (data.hasRecord && data.active) {
                handler.getPlayer().sendSystemMessage(
                        net.minecraft.network.chat.Component.translatable(
                                "message.orbiscraft.ship.travel.resumed",
                                data.destinationDimension,
                                data.getElapsedSeconds(),
                                data.getDurationSeconds(),
                                data.getProgressPercent()
                        )
                );
            }
        });
    }
}
