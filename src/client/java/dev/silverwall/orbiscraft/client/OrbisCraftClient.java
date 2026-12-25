package dev.silverwall.orbiscraft.client;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.block.LaunchPlatformBlockEntity;
import dev.silverwall.orbiscraft.block.OxygenatorBlockEntity;
import dev.silverwall.orbiscraft.block.RoomScanTracker;
import dev.silverwall.orbiscraft.client.render.ShipReplicaClient;
import dev.silverwall.orbiscraft.client.ShipTravelClient;
import dev.silverwall.orbiscraft.client.PilotSeatMapClient;
import dev.silverwall.orbiscraft.client.SpaceMoveClient;
import dev.silverwall.orbiscraft.client.SpaceSurvivalClient;
import dev.silverwall.orbiscraft.client.hud.AirBarHud;
import dev.silverwall.orbiscraft.client.render.LaunchPlatformBlockEntityRenderer;
import dev.silverwall.orbiscraft.client.render.LaunchPlatformRenderState;
import dev.silverwall.orbiscraft.client.render.OxygenatorBlockEntityRenderer;
import dev.silverwall.orbiscraft.client.render.OxygenatorRenderState;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

public final class OrbisCraftClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        BlockEntityRendererProvider<OxygenatorBlockEntity, OxygenatorRenderState> oxygenatorRenderer =
                OxygenatorBlockEntityRenderer::new;
        Registry.register(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "oxygenator"), oxygenatorRenderer);

        BlockEntityRendererProvider<LaunchPlatformBlockEntity, LaunchPlatformRenderState> platformRenderer =
                LaunchPlatformBlockEntityRenderer::new;
        Registry.register(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "launch_platform"), platformRenderer);

        ClientChunkEvents.CHUNK_LOAD.register(RoomScanTracker::onChunkLoaded);
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "air_bar"), AirBarHud::render);
        ShipReplicaClient.register();
        ShipTravelClient.register();
        PilotSeatMapClient.register();
        SpaceMoveClient.register();
        ShipCourseClient.register();
        SpaceSurvivalClient.register();
        OrbisCraft.LOGGER.info("OrbisCraft client initialized.");
    }
}
