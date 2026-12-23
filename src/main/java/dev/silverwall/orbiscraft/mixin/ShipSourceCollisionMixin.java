package dev.silverwall.orbiscraft.mixin;

import dev.silverwall.orbiscraft.block.ShipCollisionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes the original ship footprint behave like air for collision queries
 * during ascent. ShipCollisionManager supplies the same captured geometry at
 * the replica's elevated position.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class ShipSourceCollisionMixin {
    @Inject(method = "getCollisionShape", at = @At("RETURN"), cancellable = true)
    private void orbiscraft$suppressOriginalShipCollision(
            BlockGetter blockGetter,
            BlockPos pos,
            CollisionContext context,
            CallbackInfoReturnable<VoxelShape> callback
    ) {
        if (ShipCollisionManager.shouldSuppressSourceCollision(blockGetter, pos)) {
            callback.setReturnValue(Shapes.empty());
        }
    }
}
