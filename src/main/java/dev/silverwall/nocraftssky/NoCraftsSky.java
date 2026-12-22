package dev.silverwall.nocraftssky;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main entrypoint for No Crafts Sky.
 *
 * Gameplay systems are added in roadmap order, starting with the project
 * foundation before registering the first space-survival blocks and items.
 */
public final class NoCraftsSky implements ModInitializer {
    public static final String MOD_ID = "no-crafts-sky";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        LOGGER.info("No Crafts Sky {} initialized.", "0.1.0+26.4.1");
    }
}
