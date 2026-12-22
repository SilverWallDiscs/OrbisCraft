package dev.silverwall.orbiscraft.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.silverwall.orbiscraft.network.ShipReplicaPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;

/**
 * Holds the latest server snapshot and submits its blocks from the launch
 * platform renderer. Every block shares one parent transform.
 */
public final class ShipReplicaClient {
    private static volatile ShipReplicaPayload activeReplica;

    private ShipReplicaClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(ShipReplicaPayload.TYPE, (payload, context) ->
                Minecraft.getInstance().execute(() ->
                        activeReplica = payload.active() ? payload : null
                )
        );
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> activeReplica = null);
    }

    public static void submit(
            BlockPos anchor,
            String dimension,
            PoseStack poseStack,
            SubmitNodeCollector collector
    ) {
        ShipReplicaPayload replica = activeReplica;
        if (replica == null
                || !replica.dimension().equals(dimension)
                || !replica.anchor().equals(anchor)
                || replica.blocks().isEmpty()) {
            return;
        }

        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (ShipReplicaPayload.BlockEntry block : replica.blocks()) {
            minY = Math.min(minY, block.relativePos().getY());
            maxY = Math.max(maxY, block.relativePos().getY());
        }

        // In 4.7.3 this shared transform becomes the animated ascent offset.
        poseStack.pushPose();
        poseStack.translate(0.0, maxY - minY + 2.0, 0.0);
        for (ShipReplicaPayload.BlockEntry block : replica.blocks()) {
            poseStack.pushPose();
            poseStack.translate(
                    block.relativePos().getX(),
                    block.relativePos().getY(),
                    block.relativePos().getZ()
            );
            collector.submitBlock(poseStack, block.state(), 0x00F000F0, 0, 0);
            poseStack.popPose();
        }
        poseStack.popPose();
    }
}
