package dev.silverwall.orbiscraft.registry;

import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * Shared block tags used by OrbisCraft gameplay systems.
 */
public final class ModBlockTags {
    /**
     * Blocks treated as oxygen-producing vegetation by the oxygenator.
     *
     * The matching data tag also references vanilla vegetation categories,
     * and can be extended by datapacks or other mods.
     */
    public static final TagKey<Block> OXYGEN_PRODUCING_VEGETATION = TagKey.create(
            Registries.BLOCK,
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "oxygen_producing_vegetation")
    );

    private ModBlockTags() {
    }
}
