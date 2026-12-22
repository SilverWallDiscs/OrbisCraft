package dev.silverwall.orbiscraft.block;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Stores the scanned room volume and oxygen reserve for an oxygenator.
 */
public final class OxygenatorBlockEntity extends BlockEntity {
    private static final int SCAN_INTERVAL_TICKS = 100;
    private static final int PRODUCTION_INTERVAL_TICKS = 20;

    private int scanTicks;
    private int productionTicks;

    private boolean roomSealed;
    private int roomAirBlocks;
    private int vegetationBlocks;
    private int oxygenUnits;

    private String lastScanSummary;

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
                + ", required=" + requiredVegetationBlocks()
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
        return requiredVegetationBlocks();
    }

    public int getOxygenUnits() {
        return oxygenUnits;
    }

    public boolean canProduceOxygen() {
        return roomSealed
                && roomAirBlocks > 0
                && vegetationBlocks >= requiredVegetationBlocks();
    }

    private int requiredVegetationBlocks() {
        return roomAirBlocks == 0
                ? 0
                : (roomAirBlocks + RoomScanner.AIR_BLOCKS_PER_REQUIRED_PLANT - 1)
                    / RoomScanner.AIR_BLOCKS_PER_REQUIRED_PLANT;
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

        if (!roomSealed) {
            oxygenUnits = 0;
        } else if (oxygenUnits > roomAirBlocks) {
            oxygenUnits = roomAirBlocks;
        }
    }
}
