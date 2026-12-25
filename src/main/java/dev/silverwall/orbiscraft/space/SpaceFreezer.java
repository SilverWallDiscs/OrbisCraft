package dev.silverwall.orbiscraft.space;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import dev.silverwall.orbiscraft.block.ShipMaterializationSavedData;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * The cold of space: water freezes, lava turns to obsidian and cauldrons empty.
 * Changes are queued and applied at the end of the same server tick, never in
 * the middle of another block update or a ship materialization.
 */
public final class SpaceFreezer {
    private static final Set<BlockPos> PENDING = new LinkedHashSet<>();

    private SpaceFreezer() {
    }

    public static void register() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> scan(level, chunk));
        ServerTickEvents.END_SERVER_TICK.register(SpaceFreezer::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> PENDING.clear());
    }

    public static void onBlockChanged(Level level, BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel && level.dimension().equals(ModDimensions.SPACE)
                && frozen(state) != state) {
            PENDING.add(pos.immutable());
        }
    }

    private static BlockState frozen(BlockState state) {
        if (state.is(Blocks.WATER_CAULDRON) || state.is(Blocks.LAVA_CAULDRON)
                || state.is(Blocks.POWDER_SNOW_CAULDRON)) {
            return Blocks.CAULDRON.defaultBlockState();
        }
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED)) {
            return state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        if (state.getFluidState().is(FluidTags.WATER)) {
            return Blocks.ICE.defaultBlockState();
        }
        if (state.getFluidState().is(FluidTags.LAVA)) {
            return Blocks.OBSIDIAN.defaultBlockState();
        }
        return state;
    }

    private static void scan(ServerLevel level, LevelChunk chunk) {
        if (!level.dimension().equals(ModDimensions.SPACE)) return;
        LevelChunkSection[] sections = chunk.getSections();
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (!section.maybeHas(state -> frozen(state) != state)) continue;
            int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        BlockState state = section.getBlockState(x, y, z);
                        if (frozen(state) != state) {
                            PENDING.add(new BlockPos(chunk.getPos().getMinBlockX() + x,
                                    baseY + y, chunk.getPos().getMinBlockZ() + z));
                        }
                    }
                }
            }
        }
    }

    private static void tick(MinecraftServer server) {
        if (PENDING.isEmpty() || ShipMaterializationSavedData.get(server).isActive()) return;
        ServerLevel level = server.getLevel(ModDimensions.SPACE);
        if (level == null) {
            PENDING.clear();
            return;
        }
        List<BlockPos> batch = List.copyOf(PENDING);
        PENDING.clear();
        for (BlockPos pos : batch) {
            // Unloaded positions are found again by the chunk scan.
            if (!level.hasChunkAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            BlockState result = frozen(state);
            if (result != state) {
                level.setBlock(pos, result, Block.UPDATE_ALL);
            }
        }
    }
}
