package dev.silverwall.nocraftsky.world;

import dev.silverwall.nocraftsky.NoCraftsSkyMod;
import net.minecraft.registry.Registerable;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.intprovider.UniformIntProvider;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;

import java.util.OptionalLong;

/**
 * Defines the PlanetDimension type and world preset.
 */
public class PlanetDimensionType {

    public static final RegistryKey<DimensionOptions> PLANET_KEY = RegistryKey.of(
            RegistryKeys.DIMENSION,
            Identifier.of(NoCraftsSkyMod.MOD_ID, "planet")
    );

    public static final RegistryKey<DimensionType> PLANET_TYPE_KEY = RegistryKey.of(
            RegistryKeys.DIMENSION_TYPE,
            Identifier.of(NoCraftsSkyMod.MOD_ID, "planet_type")
    );

    public static final RegistryKey<World> PLANET_WORLD_KEY = RegistryKey.of(
            RegistryKeys.WORLD,
            Identifier.of(NoCraftsSkyMod.MOD_ID, "planet")
    );

    /**
     * Bootstrap the dimension type during data generation.
     */
    public static void bootstrapType(Registerable<DimensionType> context) {
        context.register(PLANET_TYPE_KEY, new DimensionType(
                OptionalLong.empty(), // fixed time
                true,  // hasSkylight
                false, // hasCeiling
                false, // ultrawarm
                true,  // natural
                1.0,   // coordinateScale
                true,  // bedWorks
                false, // respawnAnchorWorks
                -64,   // minY
                384,   // height (matches 1.21.1 default)
                384,   // logicalHeight
                BlockTags.INFINIBURN_OVERWORLD,
                Identifier.of("minecraft", "overworld"), // effects (sky, fog)
                0.0f,  // ambientLight
                new DimensionType.MonsterSettings(false, true, UniformIntProvider.create(0, 7), 0)
        ));
    }
}
