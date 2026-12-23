package dev.silverwall.orbiscraft.mixin;

import dev.silverwall.orbiscraft.block.ShipCollisionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes the original ship footprint behave like air for collision and view
 * queries during ascent. Like vanilla glass, source blocks do not suffocate
 * the player or block the camera while the moving replica is active. The
 * source states remain intact for landing transactions and crash recovery.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class ShipSourceCollisionMixin {
    @Inject(
            method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void orbiscraft$suppressOriginalShipCollision(
            BlockGetter blockGetter,
            BlockPos pos,
            CallbackInfoReturnable<VoxelShape> callback
    ) {
        orbiscraft$applySourceCollisionSuppression(blockGetter, pos, callback);
    }

    @Inject(
            method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void orbiscraft$suppressOriginalShipCollisionWithContext(
            BlockGetter blockGetter,
            BlockPos pos,
            CollisionContext context,
            CallbackInfoReturnable<VoxelShape> callback
    ) {
        orbiscraft$applySourceCollisionSuppression(blockGetter, pos, callback);
    }

    @Inject(
            method = "getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void orbiscraft$suppressOriginalShipOutline(
            BlockGetter blockGetter,
            BlockPos pos,
            CollisionContext context,
            CallbackInfoReturnable<VoxelShape> callback
    ) {
        orbiscraft$applySourceCollisionSuppression(blockGetter, pos, callback);
    }

    @Inject(
            method = "isSuffocating(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void orbiscraft$suppressOriginalShipSuffocation(
            BlockGetter blockGetter,
            BlockPos pos,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (ShipCollisionManager.shouldSuppressSourceCollision(blockGetter, pos)) {
            callback.setReturnValue(false);
        }
    }

    @Inject(
            method = "isViewBlocking(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/AABB;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void orbiscraft$suppressOriginalShipViewBlocking(
            BlockGetter blockGetter,
            BlockPos pos,
            AABB nearPlaneBox,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (ShipCollisionManager.shouldSuppressSourceCollision(blockGetter, pos)) {
            callback.setReturnValue(false);
        }
    }

    private void orbiscraft$applySourceCollisionSuppression(
            BlockGetter blockGetter,
            BlockPos pos,
            CallbackInfoReturnable<VoxelShape> callback
    ) {
        if (ShipCollisionManager.shouldSuppressSourceCollision(blockGetter, pos)) {
            callback.setReturnValue(Shapes.empty());
        }
    }
}
