package dev.silverwall.orbiscraft.block;

import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * World-persistent, server-authoritative thruster ignition preview.
 *
 * The source ship is never modified. Only the connected thruster positions and
 * sequence clock are persisted, so the preview cannot damage inventories.
 */
public final class ShipLaunchSavedData extends SavedData {
    private static final Codec<ShipLaunchSavedData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("has_record", false).forGetter(data -> data.hasRecord),
            Codec.BOOL.optionalFieldOf("active", false).forGetter(data -> data.active),
            Codec.STRING.optionalFieldOf("phase", "IDLE").forGetter(data -> data.phase),
            Codec.STRING.optionalFieldOf("source_dimension", "").forGetter(data -> data.sourceDimension),
            BlockPos.CODEC.optionalFieldOf("source_anchor", BlockPos.ZERO).forGetter(data -> data.sourceAnchor),
            Codec.LONG.optionalFieldOf("start_game_time", 0L).forGetter(data -> data.startGameTime),
            Codec.LONG.optionalFieldOf("elapsed_ticks", 0L).forGetter(data -> data.elapsedTicks),
            Codec.LONG.optionalFieldOf("duration_ticks", 0L).forGetter(data -> data.durationTicks),
            Codec.list(BlockPos.CODEC).optionalFieldOf("thruster_positions", List.<BlockPos>of())
                    .forGetter(data -> data.thrusterPositions)
    ).apply(instance, ShipLaunchSavedData::new));

    private static final SavedDataType<ShipLaunchSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("orbiscraft", "ship_launch"),
            ShipLaunchSavedData::new,
            CODEC,
            null
    );

    private boolean hasRecord;
    private boolean active;
    private String phase;
    private String sourceDimension;
    private BlockPos sourceAnchor;
    private long startGameTime;
    private long elapsedTicks;
    private long durationTicks;
    private List<BlockPos> thrusterPositions;
    private long lastCheckpointSecond;

    public ShipLaunchSavedData() {
        this(false, false, "IDLE", "", BlockPos.ZERO, 0L, 0L, 0L, List.of());
    }

    private ShipLaunchSavedData(
            boolean hasRecord,
            boolean active,
            String phase,
            String sourceDimension,
            BlockPos sourceAnchor,
            long startGameTime,
            long elapsedTicks,
            long durationTicks,
            List<BlockPos> thrusterPositions
    ) {
        this.hasRecord = hasRecord;
        this.active = active;
        this.phase = phase;
        this.sourceDimension = sourceDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.startGameTime = startGameTime;
        this.elapsedTicks = Math.max(0L, elapsedTicks);
        this.durationTicks = Math.max(0L, durationTicks);
        this.thrusterPositions = thrusterPositions.stream().map(BlockPos::immutable).toList();
        this.lastCheckpointSecond = this.elapsedTicks / 20L;
    }

    public static ShipLaunchSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean beginIgnition(
            String sourceDimension,
            BlockPos sourceAnchor,
            List<BlockPos> thrusterPositions,
            long durationTicks,
            long currentGameTime
    ) {
        if (active || durationTicks < 20L || thrusterPositions.isEmpty()) {
            return false;
        }

        this.hasRecord = true;
        this.active = true;
        this.phase = "IGNITION";
        this.sourceDimension = sourceDimension;
        this.sourceAnchor = sourceAnchor.immutable();
        this.startGameTime = currentGameTime;
        this.elapsedTicks = 0L;
        this.durationTicks = durationTicks;
        this.thrusterPositions = thrusterPositions.stream().map(BlockPos::immutable).toList();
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
        this.startGameTime = 0L;
        this.elapsedTicks = 0L;
        this.durationTicks = 0L;
        this.thrusterPositions = List.of();
        this.lastCheckpointSecond = 0L;
        setDirty();
    }

    private void tick(MinecraftServer server) {
        if (!hasRecord || !active || durationTicks <= 0L) {
            return;
        }

        long currentElapsed = Math.max(0L, server.overworld().getGameTime() - startGameTime);
        currentElapsed = Math.min(currentElapsed, durationTicks);
        boolean elapsedChanged = currentElapsed != elapsedTicks;
        elapsedTicks = currentElapsed;

        // Particle emission is server-authoritative and shared by every client.
        if ((elapsedTicks & 1L) == 0L && elapsedTicks < durationTicks) {
            ServerLevel sourceLevel = null;
            for (ServerLevel candidate : server.getAllLevels()) {
                if (candidate.dimension().identifier().toString().equals(sourceDimension)) {
                    sourceLevel = candidate;
                    break;
                }
            }

            if (sourceLevel != null) {
                for (BlockPos thruster : thrusterPositions) {
                    if (!sourceLevel.hasChunkAt(thruster)) {
                        continue;
                    }

                    double x = thruster.getX() + 0.5;
                    double y = thruster.getY() - 0.12;
                    double z = thruster.getZ() + 0.5;
                    sourceLevel.sendParticles(ParticleTypes.FLAME, x, y, z,
                            4, 0.10, 0.13, 0.10, 0.025);
                    sourceLevel.sendParticles(ParticleTypes.SMOKE, x, y - 0.12, z,
                            2, 0.08, 0.10, 0.08, 0.008);
                }
            }
        }

        long currentSecond = elapsedTicks / 20L;
        if (elapsedChanged && currentSecond != lastCheckpointSecond) {
            lastCheckpointSecond = currentSecond;
            setDirty();
        }

        if (elapsedTicks >= durationTicks && active) {
            active = false;
            phase = "IGNITION_COMPLETE";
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

    public int getThrusterCount() {
        return thrusterPositions.size();
    }

    public long getElapsedSeconds() {
        return elapsedTicks / 20L;
    }

    public long getDurationSeconds() {
        return durationTicks / 20L;
    }

    public int getProgressPercent() {
        return durationTicks <= 0L ? 0
                : (int) Math.min(100L, elapsedTicks * 100L / durationTicks);
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> get(server).tick(server));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ShipLaunchSavedData data = get(server);
            if (data.hasRecord && data.active) {
                handler.getPlayer().sendSystemMessage(
                        net.minecraft.network.chat.Component.translatable(
                                "message.orbiscraft.ship.launch.resumed",
                                data.getThrusterCount(),
                                data.getElapsedSeconds(),
                                data.getDurationSeconds(),
                                data.getProgressPercent()
                        )
                );
            }
        });
    }
}
