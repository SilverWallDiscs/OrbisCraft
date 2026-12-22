package dev.silverwall.nocraftsky;

import dev.silverwall.nocraftsky.config.NoCraftsSkyConfig;
import dev.silverwall.nocraftsky.item.ModItems;
import dev.silverwall.nocraftsky.world.PlanetChunkGenerator;
import dev.silverwall.nocraftsky.world.PlanetRegistry;
import net.fabricmc.api.ModInitializer;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NoCraftsSkyMod implements ModInitializer {

    public static final String MOD_ID = "nocraftsky";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        NoCraftsSkyConfig config = NoCraftsSkyConfig.getInstance();
        LOGGER.info("[NoCraftsSky] Config loaded: {}", config);

        // Initialize planet registry
        PlanetRegistry.initialize();

        // Register items
        ModItems.initialize();

        // Register the custom chunk generator codec
        Registry.register(
                Registries.CHUNK_GENERATOR,
                Identifier.of(MOD_ID, "planet"),
                PlanetChunkGenerator.CODEC
        );
        LOGGER.info("[NoCraftsSky] PlanetChunkGenerator registered.");
    }
}
