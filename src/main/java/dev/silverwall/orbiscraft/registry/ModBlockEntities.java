package dev.silverwall.orbiscraft.registry;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.block.OxygenatorBlockEntity;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.entity.BlockEntityType;

/**
 * Registers block entity types owned by OrbisCraft.
 */
public final class ModBlockEntities {
    public static final BlockEntityType<OxygenatorBlockEntity> OXYGENATOR = Registry.register(
            BuiltInRegistries.BLOCK_ENTITY_TYPE,
            ResourceKey.create(
                    Registries.BLOCK_ENTITY_TYPE,
                    Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "oxygenator")
            ),
            BlockEntityType.Builder.of(OxygenatorBlockEntity::new, ModBlocks.OXYGENATOR).build(null)
    );

    private ModBlockEntities() {
    }

    /**
     * Forces block entity type registration after the oxygenator block is registered.
     */
    public static void initialize() {
        // Static registration occurs when this class is initialized.
    }
}
