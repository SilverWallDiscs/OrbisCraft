package dev.silverwall.nocraftsky;

import net.fabricmc.api.ClientModInitializer;

public class NoCraftsSkyClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        NoCraftsSkyMod.LOGGER.info("[NoCraftsSky] Client initialized.");
        // Phase 5 will register skybox and planet renderers here.
    }
}
