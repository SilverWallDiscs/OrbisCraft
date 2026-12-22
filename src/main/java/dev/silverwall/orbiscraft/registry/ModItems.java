package dev.silverwall.orbiscraft.registry;

import java.util.function.Function;

import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

/**
 * Registers the independent OrbisCraft items and equippable space suit pieces.
 */
public final class ModItems {
    public static final Item FUEL_CRYSTAL = register(
            "fuel_crystal",
            Item::new,
            new Item.Properties()
    );

    public static final Item OXYGEN_TANK = register(
            "oxygen_tank",
            Item::new,
            new Item.Properties().stacksTo(1)
    );

    public static final Item SPACE_HELMET = register(
            "space_helmet",
            Item::new,
            new Item.Properties()
                    .humanoidArmor(SpaceSuitMaterial.INSTANCE, net.minecraft.world.item.equipment.ArmorType.HELMET)
                    .durability(net.minecraft.world.item.equipment.ArmorType.HELMET.getDurability(SpaceSuitMaterial.BASE_DURABILITY))
    );

    public static final Item SPACE_CHESTPLATE = register(
            "space_chestplate",
            Item::new,
            new Item.Properties()
                    .humanoidArmor(SpaceSuitMaterial.INSTANCE, net.minecraft.world.item.equipment.ArmorType.CHESTPLATE)
                    .durability(net.minecraft.world.item.equipment.ArmorType.CHESTPLATE.getDurability(SpaceSuitMaterial.BASE_DURABILITY))
    );

    public static final Item SPACE_LEGGINGS = register(
            "space_leggings",
            Item::new,
            new Item.Properties()
                    .humanoidArmor(SpaceSuitMaterial.INSTANCE, net.minecraft.world.item.equipment.ArmorType.LEGGINGS)
                    .durability(net.minecraft.world.item.equipment.ArmorType.LEGGINGS.getDurability(SpaceSuitMaterial.BASE_DURABILITY))
    );

    public static final Item SPACE_BOOTS = register(
            "space_boots",
            Item::new,
            new Item.Properties()
                    .humanoidArmor(SpaceSuitMaterial.INSTANCE, net.minecraft.world.item.equipment.ArmorType.BOOTS)
                    .durability(net.minecraft.world.item.equipment.ArmorType.BOOTS.getDurability(SpaceSuitMaterial.BASE_DURABILITY))
    );

    private ModItems() {
    }

    private static <T extends Item> T register(
            String name,
            Function<Item.Properties, T> itemFactory,
            Item.Properties properties
    ) {
        ResourceKey<Item> itemKey = ResourceKey.create(
                Registries.ITEM,
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, name)
        );

        T item = itemFactory.apply(properties.setId(itemKey));
        return Registry.register(BuiltInRegistries.ITEM, itemKey, item);
    }

    /**
     * Forces this class to initialize and register its static item fields.
     */
    public static void initialize() {
        // Static registration happens when the class is first loaded.
    }
}
