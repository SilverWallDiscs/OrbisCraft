package dev.silverwall.orbiscraft.registry;

import java.util.Map;

import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;

/**
 * Shared material and wearable equipment asset for the four-piece space suit.
 */
public final class SpaceSuitMaterial {
    public static final int BASE_DURABILITY = 28;

    public static final ResourceKey<EquipmentAsset> EQUIPMENT_ASSET = ResourceKey.create(
            EquipmentAssets.ROOT_ID,
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "space_suit")
    );

    public static final TagKey<Item> REPAIR_ITEMS = TagKey.create(
            BuiltInRegistries.ITEM.key(),
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "repairs_space_suit")
    );

    public static final ArmorMaterial INSTANCE = new ArmorMaterial(
            BASE_DURABILITY,
            Map.of(
                    ArmorType.HELMET, 3,
                    ArmorType.CHESTPLATE, 8,
                    ArmorType.LEGGINGS, 6,
                    ArmorType.BOOTS, 3
            ),
            10,
            SoundEvents.ARMOR_EQUIP_IRON,
            0.0F,
            0.0F,
            REPAIR_ITEMS,
            EQUIPMENT_ASSET
    );

    private SpaceSuitMaterial() {
    }
}
