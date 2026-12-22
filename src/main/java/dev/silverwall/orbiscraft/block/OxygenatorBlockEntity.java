package dev.silverwall.orbiscraft.block;

import java.util.LinkedHashSet;
import java.util.Set;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.registry.ModBlockEntities;
import dev.silverwall.orbiscraft.survival.PlayerAirSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Stores room state and oxygen reserve, and emits local particles at air leaks.
 *
 * The server rescans only after an inspected block changes. The client performs
 * the same event-driven scan for the room surface and uses its local leak
 * positions to display particles without additional network traffic.
 */
public final class OxygenatorBlockEntity extends BlockEntity {
    private static final int PRODUCTION_INTERVAL_TICKS = 5;
    private static final int LEAK_PARTICLE_INTERVAL_TICKS = 4;
    private static final int MAX_LEAK_PARTICLE_SOURCES = 8;

    private int productionTicks;
    private int leakParticleTicks;
    private boolean roomScanDirty = true;
    private BlockPos pendingVacuumBreachPos;

    private boolean roomSealed;
    private int roomAirBlocks;
    private int vegetationBlocks;
    private int oxygenUnits;

    private String lastScanSummary;

    private RoomScanner.Result clientRenderScan;
    private boolean clientRenderScanDirty = true;
    private final Set<BlockPos> leakPositions = new LinkedHashSet<>();

    public OxygenatorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.OXYGENATOR, pos, state);
    }

    public static void tick(
            Level level,
            BlockPos pos,
            BlockState state,
            OxygenatorBlockEntity oxygenator
    ) {
        if (level.isClientSide()) {
            oxygenator.tickClient(level);
            return;
        }

        boolean changed = false;

        if (oxygenator.roomScanDirty) {
            oxygenator.roomScanDirty = false;
            changed |= oxygenator.scanRoom(level, pos);
        }

        oxygenator.productionTicks++;
        if (oxygenator.productionTicks >= PRODUCTION_INTERVAL_TICKS) {
            oxygenator.productionTicks = 0;

            if (oxygenator.canProduceOxygen() && oxygenator.oxygenUnits < oxygenator.roomAirBlocks) {
                int nextOxygen = Math.min(
                        oxygenator.roomAirBlocks,
                        oxygenator.oxygenUnits + oxygenator.vegetationBlocks
                );
                if (nextOxygen != oxygenator.oxygenUnits) {
                    oxygenator.oxygenUnits = nextOxygen;
                    changed = true;
                }
            }
        }

        if (changed) {
            oxygenator.setChanged();
        }
    }

    private boolean scanRoom(Level level, BlockPos pos) {
        RoomScanner.Result result = RoomScanner.scan(level, pos);

        boolean oldSealed = roomSealed;
        int oldAirBlocks = roomAirBlocks;
        int oldVegetationBlocks = vegetationBlocks;
        int oldOxygenUnits = oxygenUnits;

        // A broken airtight boundary only makes the decompression sound if the
        // resulting room scan confirms that it now opens directly to vacuum.
        BlockPos confirmedBreachPos = pendingVacuumBreachPos;
        pendingVacuumBreachPos = null;
        if (oldSealed && oldOxygenUnits > 0 && !result.sealed() && confirmedBreachPos != null) {
            RoomScanTracker.playVacuumBreachSoundOnce(level, confirmedBreachPos);
        }

        // Notify only players who were in this pressurized room when its seal was lost.
        // A doorway connecting two still-sealed rooms keeps the combined scan sealed.
        if (oldSealed && oldOxygenUnits > 0 && !result.sealed()
                && PlayerAirSystem.hasNoAtmosphere(level, pos)
                && level instanceof ServerLevel serverLevel) {
            for (ServerPlayer player : serverLevel.players()) {
                if (RoomScanTracker.isPositionInTrackedRoom(level, pos, player.blockPosition())) {
                    PlayerAirSystem.triggerPressureWarning(player);
                }
            }
        }

        // Replace the old interior index only after identifying affected players.
        RoomScanTracker.update(level, pos, result);

        roomSealed = result.sealed();
        roomAirBlocks = result.airBlocks();
        vegetationBlocks = result.vegetationBlocks();

        rebuildLeakPositions(level, result.sealed(), result.leakPositions());

        if (!roomSealed) {
            oxygenUnits = 0;
        } else if (oxygenUnits > roomAirBlocks) {
            oxygenUnits = roomAirBlocks;
        }

        String summary = "sealed=" + roomSealed
                + ", air=" + roomAirBlocks
                + ", vegetation=" + vegetationBlocks
                + ", required=" + getRequiredVegetationBlocks()
                + ", production=" + canProduceOxygen()
                + ", leaks=" + leakPositions.size()
                + ", failure=" + result.failure();

        if (!summary.equals(lastScanSummary)) {
            lastScanSummary = summary;
            OrbisCraft.LOGGER.info("Oxygenator at {} scanned room: {}", pos, summary);
        }

        return oldSealed != roomSealed
                || oldAirBlocks != roomAirBlocks
                || oldVegetationBlocks != vegetationBlocks
                || oldOxygenUnits != oxygenUnits;
    }

    private void tickClient(Level level) {
        if (clientRenderScan == null || clientRenderScanDirty) {
            refreshClientRenderScan(level);
        }

        if (leakPositions.isEmpty()) {
            leakParticleTicks = 0;
            return;
        }

        leakParticleTicks++;
        if (leakParticleTicks < LEAK_PARTICLE_INTERVAL_TICKS) {
            return;
        }
        leakParticleTicks = 0;

        int emitted = 0;
        for (BlockPos leakPos : leakPositions) {
            if (emitted >= MAX_LEAK_PARTICLE_SOURCES) {
                break;
            }
            if (!level.hasChunkAt(leakPos)) {
                continue;
            }

            double x = leakPos.getX() + 0.5 + (Math.random() - 0.5) * 0.22;
            double y = leakPos.getY() + 0.5 + (Math.random() - 0.5) * 0.22;
            double z = leakPos.getZ() + 0.5 + (Math.random() - 0.5) * 0.22;
            double velocityX = (Math.random() - 0.5) * 0.018;
            double velocityY = 0.006 + Math.random() * 0.012;
            double velocityZ = (Math.random() - 0.5) * 0.018;

            level.addParticle(
                    ParticleTypes.CLOUD,
                    x, y, z,
                    velocityX, velocityY, velocityZ
            );
            emitted++;
        }
    }

    private void refreshClientRenderScan(Level level) {
        clientRenderScan = RoomScanner.scan(level, worldPosition);
        RoomScanTracker.update(level, worldPosition, clientRenderScan);

        rebuildLeakPositions(level, clientRenderScan.sealed(), clientRenderScan.leakPositions());

        clientRenderScanDirty = false;
    }

    /**
     * Rebuilds active leak sources from the latest scan. Previous event-based
     * markers survive only while their block still forms a genuine opening;
     * this prevents stale particles and prevents ordinary interior block
     * changes from being treated as additional exterior leaks.
     */
    private void rebuildLeakPositions(
            Level level,
            boolean sealed,
            java.util.List<BlockPos> scannedLeakPositions
    ) {
        Set<BlockPos> stillOpen = new LinkedHashSet<>();
        for (BlockPos trackedPos : leakPositions) {
            if (level.hasChunkAt(trackedPos)
                    && RoomScanner.isLeakOpening(level, trackedPos, level.getBlockState(trackedPos))) {
                stillOpen.add(trackedPos.immutable());
            }
        }

        leakPositions.clear();
        if (!sealed) {
            leakPositions.addAll(scannedLeakPositions);
            leakPositions.addAll(stillOpen);
        }
    }

    /**
     * Returns the client-side room snapshot for rendering. The flood-fill is
     * repeated only after a dependency block changes or a tracked chunk loads.
     */
    public RoomScanner.Result getClientRenderScan() {
        if (level == null || !level.isClientSide()) {
            return null;
        }

        if (clientRenderScan == null || clientRenderScanDirty) {
            refreshClientRenderScan(level);
        }

        return clientRenderScan;
    }

    /**
     * Called when one of the previous scan's dependencies changes. A boundary
     * wall becoming passable is retained as the exact leak source; restoring
     * an airtight state removes that marker on the next successful scan.
     */
    public void onRoomDependencyChanged(
            BlockPos changedPos,
            BlockState newState,
            boolean wasBoundaryWall,
            boolean nowSealing
    ) {
        if (nowSealing) {
            leakPositions.remove(changedPos);
        } else if (wasBoundaryWall
                && RoomScanner.isLeakOpening(level, changedPos, newState)) {
            leakPositions.add(changedPos.immutable());
        } else {
            // A newly opened cell inside the already reachable room is not
            // a leak unless it has the airtight frame of an exterior breach.
            leakPositions.remove(changedPos);
        }

        // Only a broken airtight wall is a decompression event. Opening a
        // sealed door or changing an ordinary interior block is not.
        if (wasBoundaryWall && !nowSealing && newState.isAir()
                && PlayerAirSystem.hasNoAtmosphere(level, changedPos)
                && pendingVacuumBreachPos == null) {
            pendingVacuumBreachPos = changedPos.immutable();
        }

        markRoomScanDirty();
    }

    /**
     * Invalidates the server calculation or client render snapshot according
     * to which side owns this block entity.
     */
    public void markRoomScanDirty() {
        if (level == null) {
            return;
        }

        if (level.isClientSide()) {
            clientRenderScanDirty = true;
        } else {
            roomScanDirty = true;
        }
    }

    @Override
    public void setRemoved() {
        RoomScanTracker.unregister(level, worldPosition);
        super.setRemoved();
    }

    @Override
    public void setChanged() {
        super.setChanged();

        if (level != null && !level.isClientSide()) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_ALL);
        }
    }

    public boolean isRoomSealed() {
        return roomSealed;
    }

    public int getRoomAirBlocks() {
        return roomAirBlocks;
    }

    public int getVegetationBlocks() {
        return vegetationBlocks;
    }

    public int getRequiredVegetationBlocks() {
        return roomAirBlocks == 0
                ? 0
                : (roomAirBlocks + RoomScanner.AIR_BLOCKS_PER_REQUIRED_PLANT - 1)
                    / RoomScanner.AIR_BLOCKS_PER_REQUIRED_PLANT;
    }

    public int getOxygenUnits() {
        return oxygenUnits;
    }

    /**
     * Whether the sealed room currently has stored oxygen that a player can breathe.
     */
    public boolean hasBreathableOxygen() {
        return roomSealed && roomAirBlocks > 0 && oxygenUnits > 0;
    }

    public boolean canProduceOxygen() {
        return roomSealed
                && roomAirBlocks > 0
                && vegetationBlocks >= getRequiredVegetationBlocks();
    }

    public int getOxygenPercentage() {
        if (!roomSealed || roomAirBlocks <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(100, Math.round(oxygenUnits * 100.0f / roomAirBlocks)));
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putBoolean("room_sealed", roomSealed);
        output.putInt("room_air_blocks", roomAirBlocks);
        output.putInt("vegetation_blocks", vegetationBlocks);
        output.putInt("oxygen_units", oxygenUnits);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        roomSealed = input.getBooleanOr("room_sealed", false);
        roomAirBlocks = Math.max(0, input.getIntOr("room_air_blocks", 0));
        vegetationBlocks = Math.max(0, input.getIntOr("vegetation_blocks", 0));
        oxygenUnits = Math.max(0, input.getIntOr("oxygen_units", 0));

        clientRenderScan = null;
        clientRenderScanDirty = true;
        leakPositions.clear();

        if (!roomSealed) {
            oxygenUnits = 0;
        } else if (oxygenUnits > roomAirBlocks) {
            oxygenUnits = roomAirBlocks;
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
