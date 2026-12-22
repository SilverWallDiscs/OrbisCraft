package dev.silverwall.nocraftssky.client;

import dev.silverwall.nocraftssky.NoCraftsSky;
import net.fabricmc.api.ClientModInitializer;

/**
 * Client entrypoint reserved for client-only rendering and screens.
 */
public final class NoCraftsSkyClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        NoCraftsSky.LOGGER.info("No Crafts Sky client initialized.");
    }
}
