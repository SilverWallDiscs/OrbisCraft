package dev.silverwall.orbiscraft.block;

import dev.silverwall.orbiscraft.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Client-rendered marker for one tile of the spacecraft construction footprint.
 */
public final class LaunchPlatformBlockEntity extends BlockEntity {
    public LaunchPlatformBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.LAUNCH_PLATFORM, pos, state);
    }
}
