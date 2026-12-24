package dev.silverwall.orbiscraft.space;

import dev.silverwall.orbiscraft.registry.ModDimensions;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/** Returns players who fall out of Space to the requested Overworld safety height. */
public final class SpaceFallSafety {
    private static final double RESCUE_THRESHOLD_Y = -48.0D;
    private static final double OVERWORLD_RETURN_Y = 2200.0D;

    private SpaceFallSafety() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!player.isAlive()
                        || !player.level().dimension().equals(ModDimensions.SPACE)
                        || player.getY() > RESCUE_THRESHOLD_Y) {
                    continue;
                }

                double x = player.getX();
                double z = player.getZ();
                float yaw = player.getYRot();
                float pitch = player.getXRot();
                player.stopRiding();
                TeleportTransition transition = new TeleportTransition(
                        server.overworld(),
                        new Vec3(x, OVERWORLD_RETURN_Y, z),
                        Vec3.ZERO,
                        yaw,
                        pitch,
                        TeleportTransition.DO_NOTHING
                );
                ServerPlayer rescued = player.teleport(transition);
                if (rescued != null) {
                    rescued.setDeltaMovement(Vec3.ZERO);
                    rescued.fallDistance = 0.0F;
                    rescued.setOnGround(false);
                    rescued.sendSystemMessage(Component.translatable(
                            "message.orbiscraft.space.fall_rescued"
                    ));
                }
            }
        });
    }
}
