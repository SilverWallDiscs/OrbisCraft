package dev.silverwall.orbiscraft.client;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.client.render.OxygenatorBlockEntityRenderer;
import dev.silverwall.orbiscraft.registry.ModBlockEntities;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

/**
 * Client entrypoint for OrbisCraft client-only renderers and screens.
 */
public final class OrbisCraftClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        Registry.register(
                BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "oxygenator"),
                OxygenatorBlockEntityRenderer::new
        );

        OrbisCraft.LOGGER.info("OrbisCraft client initialized.");
    }
}
