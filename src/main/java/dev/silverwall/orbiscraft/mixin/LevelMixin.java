package dev.silverwall.orbiscraft.mixin;

import dev.silverwall.orbiscraft.block.RoomScanTracker;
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
        }
    }
}
