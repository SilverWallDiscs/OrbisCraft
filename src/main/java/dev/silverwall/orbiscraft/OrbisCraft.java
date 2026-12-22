package dev.silverwall.orbiscraft;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main entrypoint for OrbisCraft.
 *
 * Gameplay systems are added in roadmap order, beginning with the project
 * foundation before registering the first spacecraft blocks and items.
 */
public final class OrbisCraft implements ModInitializer {
    public static final String MOD_ID = "orbiscraft";
    public static final String VERSION = "0.1.0+26.4";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        LOGGER.info("OrbisCraft {} initialized for Minecraft 26.4.", VERSION);
    }
}
