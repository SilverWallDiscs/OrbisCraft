package dev.silverwall.orbiscraft.client;

import dev.silverwall.orbiscraft.OrbisCraft;
import net.fabricmc.api.ClientModInitializer;

/**
 * Client entrypoint reserved for client-only rendering and screens.
 */
public final class OrbisCraftClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        OrbisCraft.LOGGER.info("OrbisCraft client initialized.");
    }
}
