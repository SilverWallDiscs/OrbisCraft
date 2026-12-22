package dev.silverwall.orbiscraft.block;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Stores the scanned room volume and oxygen reserve for an oxygenator.
 *
 * Server values are synchronized to tracking clients. The client independently
 * caches the room's voxel positions for rendering, avoiding a large per-tick
 * network payload.
 */
public final class OxygenatorBlockEntity extends BlockEntity {
    private static final int SCAN_INTERVAL_TICKS = 100;
    // Four production pulses per second make the visible room fill much faster.
    private static final int PRODUCTION_INTERVAL_TICKS = 5;
    private static final int CLIENT_RENDER_SCAN_INTERVAL_TICKS = 20;

    private int scanTicks;
    private int productionTicks;

    private boolean roomSealed;
    private int roomAirBlocks;
    private int vegetationBlocks;
    private int oxygenUnits;

    private String lastScanSummary;

    private RoomScanner.Result clientRenderScan;
    private long lastClientRenderScanTick = Long.MIN_VALUE;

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
            return;
        }

        boolean changed = false;

        oxygenator.scanTicks++;
        if (oxygenator.scanTicks >= SCAN_INTERVAL_TICKS) {
            oxygenator.scanTicks = 0;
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

        roomSealed = result.sealed();
        roomAirBlocks = result.airBlocks();
        vegetationBlocks = result.vegetationBlocks();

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

    /**
     * Returns a client-side room snapshot for the renderer, cached briefly so
     * the flood-fill is not repeated for every rendered frame.
     */
    public RoomScanner.Result getClientRenderScan() {
        if (level == null || !level.isClientSide()) {
            return null;
        }

        long gameTime = level.getGameTime();
        if (clientRenderScan == null
                || gameTime < lastClientRenderScanTick
                || gameTime - lastClientRenderScanTick >= CLIENT_RENDER_SCAN_INTERVAL_TICKS) {
            clientRenderScan = RoomScanner.scan(level, worldPosition);
            lastClientRenderScanTick = gameTime;
        }

        return clientRenderScan;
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
        lastClientRenderScanTick = Long.MIN_VALUE;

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
