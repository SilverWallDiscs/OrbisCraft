package dev.silverwall.orbiscraft.registry;

import java.util.function.Function;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.block.LaunchPlatformBlock;
import dev.silverwall.orbiscraft.block.OxygenatorBlock;
import dev.silverwall.orbiscraft.block.PilotSeatBlock;
import dev.silverwall.orbiscraft.block.SealedDoorBlock;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Registers the placeable OrbisCraft spacecraft blocks and their block items.
 */
public final class ModBlocks {
    public static final Block OXYGENATOR = register(
            "oxygenator",
            OxygenatorBlock::new,
            BlockBehaviour.Properties.of().strength(3.5F).sound(net.minecraft.world.level.block.sounds.BlockSoundSets.METAL)
    );

    public static final Block PILOT_SEAT = register(
            "pilot_seat",
            PilotSeatBlock::new,
            BlockBehaviour.Properties.of().noOcclusion().strength(2.0F).sound(net.minecraft.world.level.block.sounds.BlockSoundSets.METAL)
    );

    public static final Block THRUSTER = register(
            "thruster",
            Block::new,
            BlockBehaviour.Properties.of().strength(4.0F).sound(net.minecraft.world.level.block.sounds.BlockSoundSets.METAL)
    );

    public static final Block SEALED_DOOR = register(
            "sealed_door",
            SealedDoorBlock::new,
            BlockBehaviour.Properties.of()
                    .strength(3.0F)
                    .noOcclusion()
                    .sound(net.minecraft.world.level.block.sounds.BlockSoundSets.METAL)
    );

    public static final Block LAUNCH_PLATFORM = register(
            "launch_platform",
            LaunchPlatformBlock::new,
            BlockBehaviour.Properties.of()
                    .strength(2.0F)
                    .noOcclusion()
                    .sound(net.minecraft.world.level.block.sounds.BlockSoundSets.METAL)
    );

    private ModBlocks() {
    }

    private static Block register(
            String name,
            Function<BlockBehaviour.Properties, Block> blockFactory,
            BlockBehaviour.Properties properties
    ) {
        ResourceKey<Block> blockKey = ResourceKey.create(
                Registries.BLOCK,
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, name)
        );

        Block block = blockFactory.apply(properties.setId(blockKey));

        ResourceKey<Item> itemKey = ResourceKey.create(
                Registries.ITEM,
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, name)
        );

        BlockItem blockItem = new BlockItem(
                block,
                new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()
        );

        Registry.register(BuiltInRegistries.ITEM, itemKey, blockItem);
        return Registry.register(BuiltInRegistries.BLOCK, blockKey, block);
    }

    /**
     * Forces this class to initialize and register its static block fields.
     */
    public static void initialize() {
        // Static registration happens when this class is first loaded.
    }
}
