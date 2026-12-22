package dev.silverwall.nocraftsky.item;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

/**
 * Space suit that prevents oxygen depletion in space.
 * Phase 4: simple held item. Phase 9: proper armor piece.
 */
public class SpaceSuitItem extends Item {

    public static final String NBT_KEY = "NoCraftsSky_HasSpaceSuit";

    public SpaceSuitItem(Settings settings) {
        super(settings);
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        // Right-click to activate/toggle
        // Phase 9 will make this an equipable armor piece instead
        return TypedActionResult.success(user.getStackInHand(hand));
    }

    /**
     * Check if a player has a space suit in their inventory.
     */
    public static boolean hasSpaceSuit(PlayerEntity player) {
        return player.getInventory().containsAny(stack -> stack.getItem() instanceof SpaceSuitItem);
    }
}
