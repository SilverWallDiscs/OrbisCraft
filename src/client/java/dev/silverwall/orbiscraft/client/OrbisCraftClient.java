package dev.silverwall.orbiscraft.client;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.block.OxygenatorBlockEntity;
import dev.silverwall.orbiscraft.block.RoomScanTracker;
import dev.silverwall.orbiscraft.client.render.OxygenatorBlockEntityRenderer;
import dev.silverwall.orbiscraft.client.render.OxygenatorRenderState;
import dev.silverwall.orbiscraft.client.render.SpaceSkyboxRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

/**
 * Client entrypoint for OrbisCraft client-only renderers and screens.
 */
public final class OrbisCraftClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        BlockEntityRendererProvider<OxygenatorBlockEntity, OxygenatorRenderState> oxygenatorRenderer =
                OxygenatorBlockEntityRenderer::new;

        Registry.register(
                BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "oxygenator"),
                oxygenatorRenderer
        );

        ClientChunkEvents.CHUNK_LOAD.register(RoomScanTracker::onChunkLoaded);
        SpaceSkyboxRenderer.register();

        OrbisCraft.LOGGER.info("OrbisCraft client initialized.");
    }
}
