package dev.silverwall.orbiscraft.block;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Controls the temporary visual-only ship replica.
 * The preview is held in memory only and never changes source-world blocks.
 */
public final class ShipReplicaController {
    private static final Map<MinecraftServer, ShipReplicaPayload> ACTIVE = new WeakHashMap<>();

    private ShipReplicaController() {
    }

    public static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ShipReplicaPayload payload = ACTIVE.get(server);
            if (payload != null) {
                sendIfSupported(handler.getPlayer(), payload);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(ACTIVE::remove);
    }

    public static int start(
            ServerLevel sourceLevel,
            BlockPos sourceAnchor,
            List<ShipBlueprint.ReplicaBlock> capturedBlocks,
            List<UUID> capturedEntities
    ) {
        List<ShipReplicaPayload.BlockEntry> entries = capturedBlocks.stream()
                .map(block -> new ShipReplicaPayload.BlockEntry(block.relativePos(), block.state()))
                .toList();
        ShipReplicaPayload payload = new ShipReplicaPayload(
                true,
                sourceLevel.dimension().identifier().toString(),
                sourceAnchor,
                entries,
                capturedEntities
        );

        MinecraftServer server = sourceLevel.getServer();
        ACTIVE.put(server, payload);
        int recipients = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (sendIfSupported(player, payload)) {
                recipients++;
            }
        }
        return recipients;
    }

    public static boolean stop(MinecraftServer server) {
        ShipReplicaPayload previous = ACTIVE.remove(server);
        if (previous == null) {
            return false;
        }

        ShipReplicaPayload stopped = new ShipReplicaPayload(
                false,
                previous.dimension(),
                previous.anchor(),
                List.of(),
                List.of()
        );
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendIfSupported(player, stopped);
        }
        return true;
    }

    private static boolean sendIfSupported(ServerPlayer player, ShipReplicaPayload payload) {
        if (!ServerPlayNetworking.canSend(player, ShipReplicaPayload.TYPE)) {
            return false;
        }
        ServerPlayNetworking.send(player, payload);
        return true;
    }
}
