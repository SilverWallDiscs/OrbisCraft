package dev.silverwall.orbiscraft.client;

import java.util.ArrayList;
import java.util.List;

import dev.silverwall.orbiscraft.network.PilotSeatMapPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Cockpit orbital display visible only while the player is seated. */
public final class PilotSeatMapClient {
    private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath(
            "orbiscraft", "pilot_seat_orbital_map"
    );
    private static final int[] PLANET_COLORS = {
            0xFF5EA7D8, 0xFFCF7558, 0xFFD2B17A, 0xFF9EACB8,
            0xFFB7A1D7, 0xFF79B6A3, 0xFFD39C62, 0xFF9B9FCB
    };

    private static PilotSeatMapPayload activeMap;
    private static long clientTicks;
    private static long receivedAtTick;

    private PilotSeatMapClient() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!client.isPaused()) clientTicks++;
            if (activeMap != null && clientTicks - receivedAtTick > 20L
                    && (client.player == null || !client.player.isPassenger())) {
                activeMap = null;
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(PilotSeatMapPayload.TYPE, (payload, context) ->
                Minecraft.getInstance().execute(() -> {
                    activeMap = payload;
                    receivedAtTick = clientTicks;
                })
        );

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            activeMap = null;
            clientTicks = 0L;
            receivedAtTick = 0L;
        });

        HudElementRegistry.addLast(HUD_ID, PilotSeatMapClient::render);
    }

    private static void render(GuiGraphicsExtractor graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        PilotSeatMapPayload map = activeMap;
        if (map == null || minecraft.player == null || !minecraft.player.isPassenger()
                || minecraft.gui.screen() != null) {
            return;
        }

        double animationTime = clientTicks
                + minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        int screenWidth = graphics.guiWidth();
        int screenHeight = graphics.guiHeight();
        int panelWidth = Math.min(780, screenWidth - 28);
        int panelHeight = Math.min(500, screenHeight - 28);
        int panelX = (screenWidth - panelWidth) / 2;
        int panelY = (screenHeight - panelHeight) / 2;

        graphics.fill(panelX - 1, panelY - 1,
                panelX + panelWidth + 1, panelY + panelHeight + 1, 0xFF5B9FB7);
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, 0xE9091421);
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + 3, 0xFF74D6F0);
        graphics.fill(panelX, panelY + panelHeight - 2,
                panelX + panelWidth, panelY + panelHeight, 0xFF28465A);

        graphics.text(minecraft.font, Component.translatable("hud.orbiscraft.map.title"),
                panelX + 18, panelY + 12, 0xFFF3FAFF, true);
        graphics.text(minecraft.font, Component.translatable("hud.orbiscraft.map.subtitle"),
                panelX + 18, panelY + 26, 0xFF83C8E1, true);

        int mapAreaWidth = panelWidth - 238;
        int mapAreaHeight = panelHeight - 96;
        int centerX = panelX + 20 + mapAreaWidth / 2;
        int centerY = panelY + 70 + mapAreaHeight / 2;
        int maximumOrbit = map.planets().stream()
                .mapToInt(PilotSeatMapPayload.PlanetData::orbitRadius).max().orElse(260);
        int maximumRadius = Math.max(54, Math.min(mapAreaWidth, mapAreaHeight) / 2 - 22);
        float orbitScale = maximumRadius / (float) Math.max(1, maximumOrbit);

        for (PilotSeatMapPayload.PlanetData planet : map.planets()) {
            int radius = Math.max(18, Math.round(planet.orbitRadius() * orbitScale));
            drawDottedOrbit(graphics, centerX, centerY, radius, 0x765B829A, 10);
        }

        graphics.fill(centerX - 14, centerY - 14, centerX + 14, centerY + 14, 0x36FFB64C);
        graphics.fill(centerX - 9, centerY - 9, centerX + 9, centerY + 9, 0xFFFFB84F);
        graphics.fill(centerX - 5, centerY - 5, centerX + 5, centerY + 5, 0xFFFFE5A0);
        graphics.text(minecraft.font, Component.literal("SOL"),
                centerX + 13, centerY - 5, 0xFFFFD994, true);

        List<PlanetPosition> positions = new ArrayList<>();
        for (int index = 0; index < map.planets().size(); index++) {
            PilotSeatMapPayload.PlanetData planet = map.planets().get(index);
            int orbitRadius = Math.max(18, Math.round(planet.orbitRadius() * orbitScale));
            double angle = animationTime
                    * (0.0065D / Math.sqrt(Math.max(1, planet.orbitRadius() / 100.0D)))
                    + index * 1.13D;
            int planetX = centerX + (int) Math.round(Math.cos(angle) * orbitRadius);
            int planetY = centerY + (int) Math.round(Math.sin(angle) * orbitRadius);
            int size = index == 0 ? 11 : (index == 2 ? 13 : 9);
            positions.add(new PlanetPosition(planet, planetX, planetY, size, index));
        }

        for (PlanetPosition position : positions) {
            List<PilotSeatMapPayload.MoonData> moons = position.planet().moons();
            for (int moonIndex = 0; moonIndex < moons.size(); moonIndex++) {
                PilotSeatMapPayload.MoonData moon = moons.get(moonIndex);
                int moonRadius = 7 + Math.max(3, Math.round(moon.orbitRadius() * 0.32F));
                drawDottedOrbit(graphics, position.x(), position.y(),
                        moonRadius, 0x8A91AFC4, 8);
                double moonAngle = animationTime * 0.042D
                        + moonIndex * 1.8D + position.index() * 0.63D;
                int moonX = position.x() + (int) Math.round(Math.cos(moonAngle) * moonRadius);
                int moonY = position.y() + (int) Math.round(Math.sin(moonAngle) * moonRadius);
                graphics.fill(moonX - 2, moonY - 2, moonX + 2, moonY + 2, 0xFFE3EAF1);
                graphics.fill(moonX - 1, moonY - 1, moonX + 1, moonY + 1, 0xFFFFFFFF);
            }
        }

        PlanetPosition shipPlanet = positions.stream()
                .filter(position -> position.planet().name().equalsIgnoreCase("Terra"))
                .findFirst().orElse(positions.isEmpty() ? null : positions.get(0));

        for (PlanetPosition position : positions) {
            int color = PLANET_COLORS[position.index() % PLANET_COLORS.length];
            int half = position.size() / 2;
            graphics.fill(position.x() - half - 1, position.y() - half - 1,
                    position.x() + half + 1, position.y() + half + 1, 0xFF172536);
            graphics.fill(position.x() - half, position.y() - half,
                    position.x() - half + position.size(), position.y() - half + position.size(), color);
            graphics.fill(position.x() - half, position.y() - half,
                    position.x() - half + position.size(), position.y() - half + 2, 0x66FFFFFF);
            graphics.text(minecraft.font, Component.literal(position.planet().name()),
                    position.x() + half + 4, position.y() + half + 1, 0xFFE2EDF4, true);
        }

        if (shipPlanet != null) {
            int shipOrbit = 18;
            drawDottedOrbit(graphics, shipPlanet.x(), shipPlanet.y(),
                    shipOrbit, 0xAA50D9F2, 12);
            double shipAngle = animationTime * 0.018D + 2.35D;
            int shipX = shipPlanet.x() + (int) Math.round(Math.cos(shipAngle) * shipOrbit);
            int shipY = shipPlanet.y() + (int) Math.round(Math.sin(shipAngle) * shipOrbit);
            drawShipMarker(graphics, shipX, shipY);
            graphics.text(minecraft.font, Component.translatable("hud.orbiscraft.map.ship"),
                    shipX + 7, shipY - 4, 0xFF8CEBFF, true);
        }

        int infoX = panelX + panelWidth - 218;
        int infoY = panelY + 58;
        graphics.fill(infoX - 10, infoY, panelX + panelWidth - 14,
                panelY + panelHeight - 44, 0x9B101F2D);
        graphics.fill(infoX - 10, infoY, infoX - 8,
                panelY + panelHeight - 44, 0xFF31566B);
        graphics.text(minecraft.font,
                Component.translatable("hud.orbiscraft.map.system", map.systemName()),
                infoX, infoY + 12, 0xFFEDF7FC, true);
        graphics.text(minecraft.font,
                Component.translatable("hud.orbiscraft.map.star_class", map.starClass()),
                infoX, infoY + 30, 0xFF9DC8D8, true);

        int moonCount = map.planets().stream().mapToInt(p -> p.moons().size()).sum();
        graphics.text(minecraft.font,
                Component.translatable("hud.orbiscraft.map.planets",
                        Integer.toString(map.planets().size())),
                infoX, infoY + 62, 0xFFE1EDF4, true);
        graphics.text(minecraft.font,
                Component.translatable("hud.orbiscraft.map.moons", Integer.toString(moonCount)),
                infoX, infoY + 78, 0xFFE1EDF4, true);
        if (shipPlanet != null) {
            graphics.text(minecraft.font,
                    Component.translatable("hud.orbiscraft.map.ship_orbit", shipPlanet.planet().name()),
                    infoX, infoY + 110, 0xFF82E3F4, true);
        }

        int legendY = panelY + panelHeight - 58;
        graphics.fill(infoX, legendY, infoX + 7, legendY + 7, 0xFF67A9D5);
        graphics.text(minecraft.font, Component.translatable("hud.orbiscraft.map.legend_planet"),
                infoX + 12, legendY - 1, 0xFFCADBE5, true);
        graphics.fill(infoX + 91, legendY + 2, infoX + 95, legendY + 6, 0xFFE3EAF1);
        graphics.text(minecraft.font, Component.translatable("hud.orbiscraft.map.legend_moon"),
                infoX + 101, legendY - 1, 0xFFCADBE5, true);

        graphics.text(minecraft.font, Component.translatable("hud.orbiscraft.map.disembark"),
                panelX + 18, panelY + panelHeight - 26, 0xFF7DBBD0, true);
    }

    private static void drawDottedOrbit(
            GuiGraphicsExtractor graphics, int centerX, int centerY,
            int radius, int color, int stepDegrees
    ) {
        if (radius <= 0) return;
        for (int degrees = 0; degrees < 360; degrees += stepDegrees) {
            double angle = Math.toRadians(degrees);
            int x = centerX + (int) Math.round(Math.cos(angle) * radius);
            int y = centerY + (int) Math.round(Math.sin(angle) * radius);
            graphics.fill(x, y, x + 2, y + 2, color);
        }
    }

    private static void drawShipMarker(GuiGraphicsExtractor graphics, int x, int y) {
        graphics.fill(x - 1, y - 1, x + 8, y + 6, 0xFF14384A);
        graphics.fill(x + 1, y, x + 6, y + 4, 0xFF58DDF7);
        graphics.fill(x + 3, y - 2, x + 5, y + 6, 0xFFB8F4FF);
        graphics.fill(x - 2, y + 1, x + 1, y + 3, 0xFF3C9FBD);
        graphics.fill(x + 6, y + 1, x + 9, y + 3, 0xFF3C9FBD);
    }

    private record PlanetPosition(
            PilotSeatMapPayload.PlanetData planet, int x, int y, int size, int index
    ) {
    }
}
