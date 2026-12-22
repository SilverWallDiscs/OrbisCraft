package dev.silverwall.orbiscraft.registry;

import dev.silverwall.orbiscraft.OrbisCraft;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;

/**
 * The dedicated creative inventory tab containing every OrbisCraft item.
 */
public final class ModCreativeTabs {
    public static final ResourceKey<CreativeModeTab> ORBISCRAFT_TAB_KEY = ResourceKey.create(
            BuiltInRegistries.CREATIVE_MODE_TAB.key(),
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "space")
    );

    private ModCreativeTabs() {
    }

    public static void initialize() {
        CreativeModeTab tab = FabricCreativeModeTab.builder()
                .title(net.minecraft.network.chat.Component.translatable("itemGroup.orbiscraft.space"))
                .icon(() -> new ItemStack(ModBlocks.OXYGENATOR))
                .displayItems((parameters, output) -> {
                    output.accept(ModBlocks.OXYGENATOR);
                    output.accept(ModBlocks.PILOT_SEAT);
                    output.accept(ModBlocks.THRUSTER);
                    output.accept(ModBlocks.SEALED_DOOR);
                    output.accept(ModBlocks.LAUNCH_PLATFORM);

                    output.accept(ModItems.SPACE_HELMET);
                    output.accept(ModItems.SPACE_CHESTPLATE);
                    output.accept(ModItems.SPACE_LEGGINGS);
                    output.accept(ModItems.SPACE_BOOTS);
                    output.accept(ModItems.OXYGEN_TANK);
                    output.accept(ModItems.FUEL_CRYSTAL);
                })
                .build();

        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, ORBISCRAFT_TAB_KEY, tab);
    }
}
