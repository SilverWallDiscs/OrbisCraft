package dev.silverwall.orbiscraft.registry;

import dev.silverwall.orbiscraft.OrbisCraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Resource keys for OrbisCraft dimensions.
 *
 * The space dimension itself is data-driven and declared under
 * data/orbiscraft/dimension/space.json.
 */
public final class ModDimensions {
    public static final ResourceKey<Level> SPACE = ResourceKey.create(
            Registries.DIMENSION,
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "space")
    );

    private ModDimensions() {
    }
}
