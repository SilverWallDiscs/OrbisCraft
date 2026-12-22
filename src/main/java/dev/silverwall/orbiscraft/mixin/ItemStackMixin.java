package dev.silverwall.orbiscraft.mixin;

import java.util.function.Consumer;

import dev.silverwall.orbiscraft.registry.ModItems;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps broken OrbisCraft suit pieces as repairable equipped items.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
    @Inject(method = "applyDamage", at = @At("HEAD"), cancellable = true)
    private void orbiscraft$keepBrokenSpaceSuit(int newDamage, ServerPlayer player,
                                                 Consumer<ItemStack> onBreak, CallbackInfo ci) {
        ItemStack stack = (ItemStack) (Object) this;
        if (newDamage < stack.getMaxDamage()) {
            return;
        }

        if (stack.is(ModItems.SPACE_HELMET)
                || stack.is(ModItems.SPACE_CHESTPLATE)
                || stack.is(ModItems.SPACE_LEGGINGS)
                || stack.is(ModItems.SPACE_BOOTS)) {
            stack.setDamageValue(stack.getMaxDamage());
            ci.cancel();
        }
    }
}
