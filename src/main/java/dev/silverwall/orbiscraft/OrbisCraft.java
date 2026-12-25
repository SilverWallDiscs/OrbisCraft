package dev.silverwall.orbiscraft;

import dev.silverwall.orbiscraft.block.PilotSeatController;
import dev.silverwall.orbiscraft.block.RoomScanTracker;
import dev.silverwall.orbiscraft.block.ShipTravelSavedData;
import dev.silverwall.orbiscraft.block.ShipLaunchSavedData;
import dev.silverwall.orbiscraft.block.ShipReplicaController;
import dev.silverwall.orbiscraft.network.PilotSeatMapPayload;
import dev.silverwall.orbiscraft.network.PilotSeatLaunchPayload;
import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import dev.silverwall.orbiscraft.network.ShipPlayerMotionPayload;
import dev.silverwall.orbiscraft.network.SpaceMovePayload;
import dev.silverwall.orbiscraft.network.ShipTravelPayload;
import dev.silverwall.orbiscraft.network.SpaceFallSnapshotAckPayload;
import dev.silverwall.orbiscraft.command.OrbisCraftCommands;
import dev.silverwall.orbiscraft.registry.ModBlockEntities;
import dev.silverwall.orbiscraft.registry.ModBlocks;
import dev.silverwall.orbiscraft.registry.ModCreativeTabs;
import dev.silverwall.orbiscraft.registry.ModItems;
import dev.silverwall.orbiscraft.registry.ModSounds;
import dev.silverwall.orbiscraft.survival.PlayerAirSystem;
import dev.silverwall.orbiscraft.space.SpaceCelestialManager;
import dev.silverwall.orbiscraft.space.SpaceFallSafety;
import dev.silverwall.orbiscraft.space.SpaceFreezer;
import dev.silverwall.orbiscraft.space.ShipCourseSavedData;
import dev.silverwall.orbiscraft.space.StarSystemSavedData;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class OrbisCraft implements ModInitializer {
    public static final String MOD_ID = "orbiscraft";
    public static final String VERSION = "0.25.5+26.4";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        ModBlocks.initialize();
        ModBlockEntities.initialize();
        ModItems.initialize();
        ModSounds.initialize();
        ModCreativeTabs.initialize();
        OrbisCraftCommands.register();
        ShipLaunchSavedData.register();
        ShipReplicaPayload.register();
        ShipTravelPayload.register();
        SpaceFallSnapshotAckPayload.register();
        ShipPlayerMotionPayload.register();
        SpaceMovePayload.register();
        PilotSeatMapPayload.register();
        PilotSeatLaunchPayload.register();
        PilotSeatController.register();
        SpaceFallSafety.register();
        SpaceCelestialManager.register();
        StarSystemSavedData.register();
        ShipCourseSavedData.register();
        // ShipTravelSavedData owns the durable launch-time passenger manifest. The
        // ascent controller preserves it through landing even if passengers fall off.
        ShipReplicaController.register();
        ShipTravelSavedData.register();
        PlayerAirSystem.register();
        SpaceFreezer.register();
        ServerChunkEvents.CHUNK_LOAD.register((world, chunk, generated) ->
                RoomScanTracker.onChunkLoaded(world, chunk));
        LOGGER.info("OrbisCraft {} initialized for Minecraft 26.4.", VERSION);
    }
}
