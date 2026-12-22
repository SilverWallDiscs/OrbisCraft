package dev.silverwall.orbiscraft.registry;

import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;

/**
 * Biome tags that describe the environment for OrbisCraft survival effects.
 */
public final class ModBiomeTags {
    /**
     * Biomes with no breathable atmosphere. Planet datapacks can add their
     * custom biomes to this tag to enable vacuum-only pressure effects.
     */
    public static final TagKey<Biome> NO_ATMOSPHERE = TagKey.create(
            Registries.BIOME,
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "no_atmosphere")
    );

    private ModBiomeTags() {
    }
}
