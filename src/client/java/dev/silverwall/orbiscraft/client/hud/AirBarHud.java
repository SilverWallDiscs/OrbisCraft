package dev.silverwall.orbiscraft.client.hud;

import dev.silverwall.orbiscraft.registry.ModItems;
import dev.silverwall.orbiscraft.survival.PlayerAirSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;

public final class AirBarHud {
    private static final int BAR_WIDTH = 92;
    private static final int BAR_HEIGHT = 7;
    private AirBarHud() {}

    public static void render(GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isCreative() || mc.player.isSpectator()) return;
        if (!PlayerAirSystem.hasNoAtmosphere(mc.level, mc.player.blockPosition())
                || !mc.player.getItemBySlot(EquipmentSlot.HEAD).is(ModItems.SPACE_HELMET)) return;
        int oxygen = mc.player.getAttachedOrElse(PlayerAirSystem.SUIT_OXYGEN, PlayerAirSystem.MAX_OXYGEN);
        oxygen = Math.max(0, Math.min(PlayerAirSystem.MAX_OXYGEN, oxygen));
        int percent = Math.round(oxygen * 100.0F / PlayerAirSystem.MAX_OXYGEN);
        int x = graphics.guiWidth() / 2 - BAR_WIDTH / 2;
        int y = graphics.guiHeight() - 58;
        int color = percent > 50 ? 0xFF71D8F5 : percent > 20 ? 0xFFFFC857 : 0xFFFF6666;
        graphics.text(mc.font, Component.translatable("hud.orbiscraft.oxygen"), x, y - 11, 0xFFE8F7FF, true);
        graphics.text(mc.font, percent + "%", x + BAR_WIDTH - 22, y - 11, color, true);
        graphics.fill(x - 1, y - 1, x + BAR_WIDTH + 1, y + BAR_HEIGHT + 1, 0xD0000000);
        graphics.fill(x, y, x + BAR_WIDTH, y + BAR_HEIGHT, 0xFF17232D);
        int filled = Math.round((BAR_WIDTH - 2) * oxygen / (float) PlayerAirSystem.MAX_OXYGEN);
        if (filled > 0) graphics.fill(x + 1, y + 1, x + 1 + filled, y + BAR_HEIGHT - 1, color);
    }
}
