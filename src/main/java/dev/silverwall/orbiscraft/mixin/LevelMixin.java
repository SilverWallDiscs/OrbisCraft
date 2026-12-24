package dev.silverwall.orbiscraft.mixin;

import dev.silverwall.orbiscraft.block.RoomScanTracker;
import dev.silverwall.orbiscraft.space.SpaceFreezer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Observes successful world block-state changes so oxygenators can invalidate
 * affected room scans and record the exact position of a newly opened wall.
 */
@Mixin(Level.class)
public abstract class LevelMixin {
    /**
     * The Overworld remains tall enough for the temporary orbital collision
     * body and passengers, but its build surface ends at Y=1500. The ship is
     * materialized in orbiscraft:space instead of placing blocks above here.
     */
    @Inject(method = "setBlock", at = @At("HEAD"), cancellable = true)
    private void orbiscraft$preventOverworldBlocksAboveOrbit(
            BlockPos pos,
            BlockState state,
            int updateFlags,
            int updateLimit,
            CallbackInfoReturnable<Boolean> callback
    ) {
        Level level = (Level) (Object) this;
        if (level.dimension().equals(Level.OVERWORLD)
                && pos.getY() >= 1500
                && !state.isAir()) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "setBlock", at = @At("RETURN"))
    private void orbiscraft$afterSetBlock(
            BlockPos pos,
            BlockState state,
            int updateFlags,
            int updateLimit,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (callback.getReturnValue()) {
            RoomScanTracker.onBlockChanged((Level) (Object) this, pos, state);
            SpaceFreezer.onBlockChanged((Level) (Object) this, pos, state);
        }
    }
}
