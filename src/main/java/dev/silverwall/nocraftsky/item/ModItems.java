package dev.silverwall.nocraftsky.item;

import dev.silverwall.nocraftsky.NoCraftsSkyMod;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

/**
 * Registry for all mod items.
 */
public class ModItems {

    public static final Item SPACE_SUIT = register("space_suit", new SpaceSuitItem(
            new Item.Settings().maxCount(1)
    ));

    private static Item register(String id, Item item) {
        return Registry.register(Registries.ITEM, Identifier.of(NoCraftsSkyMod.MOD_ID, id), item);
    }

    public static void initialize() {
        // Add items to creative inventory tab
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(entries -> {
            entries.add(SPACE_SUIT);
        });

        NoCraftsSkyMod.LOGGER.info("[NoCraftsSky] Items registered.");
    }
}
