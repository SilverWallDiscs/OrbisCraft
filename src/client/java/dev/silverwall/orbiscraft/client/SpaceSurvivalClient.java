package dev.silverwall.orbiscraft.client;

import dev.silverwall.orbiscraft.OrbisCraft;
import dev.silverwall.orbiscraft.registry.ModDimensions;
import dev.silverwall.orbiscraft.registry.ModSounds;
import dev.silverwall.orbiscraft.survival.PlayerAirSystem;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public final class SpaceSurvivalClient {
    private static final Identifier HELMET_OVERLAY = Identifier.fromNamespaceAndPath(
            OrbisCraft.MOD_ID, "textures/gui/space_helmet_overlay.png");
    private static final int CALM_INTERVAL = 200;
    private static SoundInstance distress;
    private static SoundInstance calm;
    private static SoundInstance regain;
    private static int previousAsphyxia;
    private static int calmCountdown = CALM_INTERVAL;
    private static boolean wasBreathingCalmly;
    private static boolean wasAirlockAlarmActive;
    private SpaceSurvivalClient() {}

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(SpaceSurvivalClient::tick);
        HudElementRegistry.attachElementAfter(
                VanillaHudElements.MISC_OVERLAYS,
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "helmet_overlay"),
                SpaceSurvivalClient::renderHelmetOverlay);
        HudElementRegistry.addLast(
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "asphyxiation_blackout"),
                SpaceSurvivalClient::renderBlackout);
        HudElementRegistry.addLast(
                Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "airlock_pressure_warning"),
                SpaceSurvivalClient::renderAirlockWarning);
    }

    private static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null || !mc.player.isAlive()) {
            stopAll(mc);
            previousAsphyxia = 0;
            calmCountdown = CALM_INTERVAL;
            wasBreathingCalmly = false;
            wasAirlockAlarmActive = false;
            return;
        }
        var player = mc.player;
        int asphyxia = player.getAttachedOrElse(PlayerAirSystem.ASPHYXIATION_TICKS, 0);
        int oxygen = player.getAttachedOrElse(PlayerAirSystem.SUIT_OXYGEN, PlayerAirSystem.MAX_OXYGEN);
        int recovery = player.getAttachedOrElse(PlayerAirSystem.RECOVERY_TICKS, 0);
        boolean audible = player.getAttachedOrElse(PlayerAirSystem.ASPHYXIATION_AUDIBLE, false);
        boolean phaseTwoRecovery = player.getAttachedOrElse(PlayerAirSystem.RECOVERED_FROM_PHASE_TWO, false);
        boolean airlockAlarmActive = player.getAttachedOrElse(PlayerAirSystem.PRESSURE_WARNING_ACTIVE, false);
        if (airlockAlarmActive && !wasAirlockAlarmActive) playAirlockAlarm(mc);
        wasAirlockAlarmActive = airlockAlarmActive;
        boolean completeSuit = PlayerAirSystem.isWearingCompleteSpaceSuit(player);

        if (asphyxia > 0) {
            if (previousAsphyxia == 0 && audible && completeSuit) playDistress(mc);
            stopCalm(mc);
        } else if (previousAsphyxia > 0) {
            stopDistress(mc);
            if (recovery > 0 && phaseTwoRecovery && audible && completeSuit) playRegain(mc);
        }

        if (!completeSuit) {
            stopDistress(mc);
            if (regain != null) {
                mc.getSoundManager().stop(regain);
                regain = null;
            }
        }

        boolean calmAllowed = mc.level.dimension().equals(ModDimensions.SPACE)
                && completeSuit && oxygen > 0 && asphyxia == 0 && recovery == 0
                && !player.isCreative() && !player.isSpectator();
        if (calmAllowed) {
            if (!wasBreathingCalmly) calmCountdown = CALM_INTERVAL;
            if (--calmCountdown <= 0) {
                playCalm(mc);
                calmCountdown = CALM_INTERVAL;
            }
        } else {
            calmCountdown = CALM_INTERVAL;
            stopCalm(mc);
        }
        if (!PlayerAirSystem.hasNoAtmosphere(mc.level, player.blockPosition())) {
            stopAll(mc);
        }

        previousAsphyxia = asphyxia;
        wasBreathingCalmly = calmAllowed;
    }

    private static void playDistress(Minecraft mc) {
        stopDistress(mc);
        distress = SimpleSoundInstance.forLocalAmbience(ModSounds.DISPAIR_RESPIRATION, 1.0F, 1.0F);
        mc.getSoundManager().play(distress);
    }
    private static void playCalm(Minecraft mc) {
        stopCalm(mc);
        calm = SimpleSoundInstance.forLocalAmbience(ModSounds.CALM_RESPIRATION, 1.0F, 1.0F);
        mc.getSoundManager().play(calm);
    }
    private static void playRegain(Minecraft mc) {
        if (regain != null) mc.getSoundManager().stop(regain);
        regain = SimpleSoundInstance.forLocalAmbience(ModSounds.REGAIN_AIR_AFTER_ALMOST_DYING, 1.0F, 1.0F);
        mc.getSoundManager().play(regain);
    }
    private static void playAirlockAlarm(Minecraft mc) {
        mc.getSoundManager().play(
                SimpleSoundInstance.forLocalAmbience(ModSounds.AIRLOCK_ALARM, 1.0F, 1.0F));
    }
    private static void stopDistress(Minecraft mc) {
        if (distress != null) { mc.getSoundManager().stop(distress); distress = null; }
    }
    private static void stopCalm(Minecraft mc) {
        if (calm != null) { mc.getSoundManager().stop(calm); calm = null; }
    }
    private static void stopAll(Minecraft mc) {
        stopDistress(mc);
        stopCalm(mc);
        if (regain != null) { mc.getSoundManager().stop(regain); regain = null; }
    }

    private static void renderHelmetOverlay(GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !PlayerAirSystem.isWearingSpaceHelmet(mc.player)) return;
        // Source dimensions match the 240x135 PNG; destination dimensions fill the GUI,
        // intentionally stretching the helmet glass to the current screen aspect ratio.
        graphics.blit(GuiPipeline.TEXTURED, HELMET_OVERLAY, 0, 0, 0.0F, 0.0F,
                graphics.guiWidth(), graphics.guiHeight(), 240, 135, 240, 135);
    }

    private static void renderAirlockWarning(GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null
                || !mc.player.getAttachedOrElse(PlayerAirSystem.PRESSURE_WARNING_ACTIVE, false)) {
            return;
        }

        Component warning = Component.translatable("hud.orbiscraft.airlock_warning");
        int textWidth = mc.font.width(warning);
        int panelWidth = textWidth + 28;
        int left = (graphics.guiWidth() - panelWidth) / 2;
        int top = 12;
        boolean pulse = mc.level != null && (mc.level.getGameTime() / 5L) % 2L == 0L;
        int accent = pulse ? 0xFFFF3B3B : 0xFFB52B2B;

        graphics.fill(left, top, left + panelWidth, top + 22, 0xD0101018);
        graphics.fill(left, top, left + panelWidth, top + 2, accent);
        graphics.fill(left, top + 20, left + panelWidth, top + 22, accent);
        graphics.text(mc.font, warning, left + 14, top + 7,
                pulse ? 0xFFFF7777 : 0xFFFFB0B0, true);
    }

    private static void renderBlackout(GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isAlive() || mc.player.isCreative() || mc.player.isSpectator()) return;
        int asphyxia = mc.player.getAttachedOrElse(PlayerAirSystem.ASPHYXIATION_TICKS, 0);
        int recovery = mc.player.getAttachedOrElse(PlayerAirSystem.RECOVERY_TICKS, 0);
        int fadeFrom = mc.player.getAttachedOrElse(PlayerAirSystem.RECOVERY_FADE_FROM, 0);
        float alpha = 0.0F;
        if (asphyxia > 0) {
            alpha = Math.min(1.0F, Math.max(0.0F, asphyxia - 1.0F) / PlayerAirSystem.PHASE_ONE_TICKS);
        } else if (recovery > 0) {
            float start = fadeFrom >= PlayerAirSystem.PHASE_TWO_START_TICK ? 1.0F
                    : Math.min(1.0F, Math.max(0.0F, fadeFrom - 1.0F) / PlayerAirSystem.PHASE_ONE_TICKS);
            alpha = start * recovery / PlayerAirSystem.RECOVERY_DURATION_TICKS;
        }
        if (alpha > 0.0F) {
            int opacity = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
            graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), opacity << 24);
        }
    }
}
