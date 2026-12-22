package dev.silverwall.orbiscraft.client.hud;

import dev.silverwall.orbiscraft.survival.PlayerAirSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Minimal air meter shown only in environments with no breathable atmosphere.
 * The value itself is synchronized from the authoritative server attachment.
 */
public final class AirBarHud {
    private static final int BAR_WIDTH = 92;
    private static final int BAR_HEIGHT = 7;

    private AirBarHud() {
    }

    public static void render(GuiGraphicsExtractor graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }

        if (!PlayerAirSystem.hasNoAtmosphere(minecraft.level, minecraft.player.blockPosition())) {
            return;
        }

        int air = minecraft.player.getAttachedOrElse(
                PlayerAirSystem.AIR_SUPPLY,
                PlayerAirSystem.MAX_AIR
        );
        air = Math.max(0, Math.min(PlayerAirSystem.MAX_AIR, air));
        int percentage = Math.round(air * 100.0F / PlayerAirSystem.MAX_AIR);

        int screenWidth = minecraft.getWindow().getGuiScaledWidth();
        int screenHeight = minecraft.getWindow().getGuiScaledHeight();
        int x = screenWidth / 2 - BAR_WIDTH / 2;
        int y = screenHeight - 58;

        int valueColor = percentage > 50 ? 0xFF71D8F5
                : percentage > 20 ? 0xFFFFC857
                : 0xFFFF6666;

        graphics.text(
                minecraft.font,
                Component.translatable("hud.orbiscraft.air").getString(),
                x,
                y - 11,
                0xFFE8F7FF,
                true
        );
        graphics.text(
                minecraft.font,
                percentage + "%",
                x + BAR_WIDTH - 22,
                y - 11,
                valueColor,
                true
        );

        graphics.fill(x - 1, y - 1, x + BAR_WIDTH + 1, y + BAR_HEIGHT + 1, 0xD0000000);
        graphics.fill(x, y, x + BAR_WIDTH, y + BAR_HEIGHT, 0xFF17232D);

        int innerWidth = BAR_WIDTH - 2;
        int filledWidth = Math.round(innerWidth * air / (float) PlayerAirSystem.MAX_AIR);
        if (filledWidth > 0) {
            graphics.fill(x + 1, y + 1, x + 1 + filledWidth, y + BAR_HEIGHT - 1, valueColor);
        }
    }
}
