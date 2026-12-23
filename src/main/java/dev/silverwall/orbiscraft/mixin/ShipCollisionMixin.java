package dev.silverwall.orbiscraft.mixin;

import java.util.ArrayList;
import java.util.List;

import dev.silverwall.orbiscraft.block.ShipCollisionManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds the moving ship's real block collision shapes to entity movement on
 * both logical sides, without changing the source world blocks.
 */
@Mixin(Entity.class)
public abstract class ShipCollisionMixin {
    @Inject(method = "collectAllColliders", at = @At("RETURN"), cancellable = true)
    private static void orbiscraft$appendMovingShipCollisions(
            Entity source,
            Level level,
            AABB boundingBox,
            CallbackInfoReturnable<List<VoxelShape>> callback
    ) {
        List<VoxelShape> shipCollisions = ShipCollisionManager.collectCollisions(
                source,
                level,
                boundingBox
        );
        List<VoxelShape> combined = new ArrayList<>(callback.getReturnValue());
        ShipCollisionManager.filterSourceCollisions(source, level, boundingBox, combined);
        combined.addAll(shipCollisions);
        if (!combined.equals(callback.getReturnValue())) {
            callback.setReturnValue(combined);
        }
    }
}
