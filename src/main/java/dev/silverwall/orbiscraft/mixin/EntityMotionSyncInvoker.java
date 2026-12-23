package dev.silverwall.orbiscraft.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Exposes the Minecraft 26.4 Entity markHurt() tracking hook so server-side
 * moving-ship collision corrections are sent to tracking clients.
 */
@Mixin(Entity.class)
public interface EntityMotionSyncInvoker {
    @Invoker("markHurt")
    void orbiscraft$markHurt();
}
