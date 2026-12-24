package dev.silverwall.orbiscraft.client;

import java.util.ArrayList;
import java.util.List;

import dev.silverwall.orbiscraft.network.PilotSeatMapPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Interactive cockpit map. Using a real Screen releases the captured game
 * mouse, shows the pointer, and routes clicks to planets and moons.
 */
public final class PilotSeatMapScreen extends Screen {
    private static final int[] PLANET_COLORS = {
            0xFF5EA7D8, 0xFFCF7558, 0xFFD2B17A, 0xFF9EACB8,
            0xFFB7A1D7, 0xFF79B6A3, 0xFFD39C62, 0xFF9B9FCB
    };

    private final PilotSeatMapPayload map;
    private String selectedBody;
    private boolean selectedMoon;

    public PilotSeatMapScreen(PilotSeatMapPayload map) {
        super(Component.translatable("hud.orbiscraft.map.title"));
        this.map = map;
        this.selectedBody = map.planets().stream()
                .filter(planet -> planet.name().equalsIgnoreCase("Terra"))
                .map(PilotSeatMapPayload.PlanetData::name)
                .findFirst()
                .orElse(map.planets().isEmpty() ? "" : map.planets().getFirst().name());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);

        double animationTime = animationTime() + graphics.partialTicks();
        MapLayout layout = createLayout(animationTime);
        int mouseX = graphics.mouseX();
        int mouseY = graphics.mouseY();

        graphics.fill(0, 0, width, height, 0xE807101B);
        graphics.fill(layout.panelX() - 1, layout.panelY() - 1,
                layout.panelX() + layout.panelWidth() + 1,
                layout.panelY() + layout.panelHeight() + 1, 0xFF5B9FB7);
        graphics.fill(layout.panelX(), layout.panelY(),
                layout.panelX() + layout.panelWidth(),
                layout.panelY() + layout.panelHeight(), 0xF0091421);
        graphics.fill(layout.panelX(), layout.panelY(),
                layout.panelX() + layout.panelWidth(), layout.panelY() + 3, 0xFF74D6F0);
        graphics.fill(layout.panelX(), layout.panelY() + layout.panelHeight() - 2,
                layout.panelX() + layout.panelWidth(),
                layout.panelY() + layout.panelHeight(), 0xFF28465A);

        graphics.text(font, Component.translatable("hud.orbiscraft.map.title"),
                layout.panelX() + 18, layout.panelY() + 12, 0xFFF3FAFF, true);
        graphics.text(font, Component.translatable("hud.orbiscraft.map.subtitle"),
                layout.panelX() + 18, layout.panelY() + 26, 0xFF83C8E1, true);

        if (map.groundLaunchAvailable()) {
            renderGroundLaunch(graphics, layout);
            return;
        }

        for (PlanetNode planet : layout.planets()) {
            drawDottedOrbit(graphics, layout.centerX(), layout.centerY(),
                    planet.orbitRadius(), 0x765B829A, 10);
        }

        graphics.fill(layout.centerX() - 14, layout.centerY() - 14,
                layout.centerX() + 14, layout.centerY() + 14, 0x36FFB64C);
        graphics.fill(layout.centerX() - 9, layout.centerY() - 9,
                layout.centerX() + 9, layout.centerY() + 9, 0xFFFFB84F);
        graphics.fill(layout.centerX() - 5, layout.centerY() - 5,
                layout.centerX() + 5, layout.centerY() + 5, 0xFFFFE5A0);
        graphics.text(font, Component.literal("SOL"),
                layout.centerX() + 13, layout.centerY() - 5, 0xFFFFD994, true);

        for (MoonNode moon : layout.moons()) {
            drawDottedOrbit(graphics, moon.parentX(), moon.parentY(),
                    moon.orbitRadius(), 0x8A91AFC4, 8);

            if (selectedMoon && selectedBody.equals(moon.moon().name())) {
                graphics.fill(moon.x() - 5, moon.y() - 5,
                        moon.x() + 6, moon.y() + 6, 0xFF5BE2F6);
            }
            graphics.fill(moon.x() - 2, moon.y() - 2,
                    moon.x() + 2, moon.y() + 2, 0xFFE3EAF1);
            graphics.fill(moon.x() - 1, moon.y() - 1,
                    moon.x() + 1, moon.y() + 1, 0xFFFFFFFF);
        }

        for (PlanetNode planet : layout.planets()) {
            int color = PLANET_COLORS[planet.index() % PLANET_COLORS.length];
            int half = planet.size() / 2;
            boolean selected = !selectedMoon && selectedBody.equals(planet.planet().name());
            boolean hovered = contains(mouseX, mouseY, planet.x(), planet.y(), planet.size() + 5);

            if (selected || hovered) {
                graphics.fill(planet.x() - half - 4, planet.y() - half - 4,
                        planet.x() + half + 4, planet.y() + half + 4,
                        selected ? 0xFFB5EEFF : 0xFF56849A);
            }

            graphics.fill(planet.x() - half - 1, planet.y() - half - 1,
                    planet.x() + half + 1, planet.y() + half + 1, 0xFF172536);
            graphics.fill(planet.x() - half, planet.y() - half,
                    planet.x() - half + planet.size(),
                    planet.y() - half + planet.size(), color);
            graphics.fill(planet.x() - half, planet.y() - half,
                    planet.x() - half + planet.size(),
                    planet.y() - half + 2, 0x66FFFFFF);
            graphics.text(font, Component.literal(planet.planet().name()),
                    planet.x() + half + 4, planet.y() + half + 1, 0xFFE2EDF4, true);
        }

        PlanetNode shipPlanet = layout.planets().stream()
                .filter(planet -> planet.planet().name().equalsIgnoreCase("Terra"))
                .findFirst()
                .orElse(layout.planets().isEmpty() ? null : layout.planets().getFirst());

        if (shipPlanet != null) {
            int shipOrbit = 18;
            drawDottedOrbit(graphics, shipPlanet.x(), shipPlanet.y(),
                    shipOrbit, 0xAA50D9F2, 12);
            double shipAngle = animationTime * 0.018D + 2.35D;
            int shipX = shipPlanet.x() + (int) Math.round(Math.cos(shipAngle) * shipOrbit);
            int shipY = shipPlanet.y() + (int) Math.round(Math.sin(shipAngle) * shipOrbit);
            drawShipMarker(graphics, shipX, shipY);
            graphics.text(font, Component.translatable("hud.orbiscraft.map.ship"),
                    shipX + 7, shipY - 4, 0xFF8CEBFF, true);
        }

        int infoX = layout.panelX() + layout.panelWidth() - 218;
        int infoY = layout.panelY() + 58;
        graphics.fill(infoX - 10, infoY, layout.panelX() + layout.panelWidth() - 14,
                layout.panelY() + layout.panelHeight() - 44, 0x9B101F2D);
        graphics.fill(infoX - 10, infoY, infoX - 8,
                layout.panelY() + layout.panelHeight() - 44, 0xFF31566B);
        graphics.text(font,
                Component.translatable("hud.orbiscraft.map.system", map.systemName()),
                infoX, infoY + 12, 0xFFEDF7FC, true);
        graphics.text(font,
                Component.translatable("hud.orbiscraft.map.star_class", map.starClass()),
                infoX, infoY + 30, 0xFF9DC8D8, true);

        int moonCount = map.planets().stream().mapToInt(planet -> planet.moons().size()).sum();
        graphics.text(font,
                Component.translatable("hud.orbiscraft.map.planets",
                        Integer.toString(map.planets().size())),
                infoX, infoY + 62, 0xFFE1EDF4, true);
        graphics.text(font,
                Component.translatable("hud.orbiscraft.map.moons", Integer.toString(moonCount)),
                infoX, infoY + 78, 0xFFE1EDF4, true);

        if (!selectedBody.isBlank()) {
            graphics.text(font,
                    Component.translatable("hud.orbiscraft.map.selected", selectedBody),
                    infoX, infoY + 112, 0xFF82E3F4, true);
            graphics.text(font,
                    Component.translatable(selectedMoon
                            ? "hud.orbiscraft.map.selected_moon"
                            : "hud.orbiscraft.map.selected_planet"),
                    infoX, infoY + 128, 0xFF9DC8D8, true);
        }

        int legendY = layout.panelY() + layout.panelHeight() - 58;
        graphics.fill(infoX, legendY, infoX + 7, legendY + 7, 0xFF67A9D5);
        graphics.text(font, Component.translatable("hud.orbiscraft.map.legend_planet"),
                infoX + 12, legendY - 1, 0xFFCADBE5, true);
        graphics.fill(infoX + 91, legendY + 2, infoX + 95, legendY + 6, 0xFFE3EAF1);
        graphics.text(font, Component.translatable("hud.orbiscraft.map.legend_moon"),
                infoX + 101, legendY - 1, 0xFFCADBE5, true);

        graphics.text(font, Component.translatable("hud.orbiscraft.map.click_prompt"),
                layout.panelX() + 18, layout.panelY() + layout.panelHeight() - 42,
                0xFF8DDDF2, true);
        graphics.text(font, Component.translatable("hud.orbiscraft.map.close_prompt"),
                layout.panelX() + 18, layout.panelY() + layout.panelHeight() - 26,
                0xFF7DBBD0, true);
    }

    private void renderGroundLaunch(GuiGraphicsExtractor graphics, MapLayout layout) {
        boolean wide = layout.panelWidth() >= 520;
        int earthX = layout.panelX() + (wide ? 230 : layout.panelWidth() / 2);
        int earthY = layout.panelY() + layout.panelHeight() / 2 + 4;
        int radius = Math.max(42, Math.min(72, layout.panelHeight() / 5));
        drawDottedOrbit(graphics, earthX, earthY, radius + 8, 0xA95DC7E8, 8);
        graphics.fill(earthX - radius - 4, earthY - radius - 4, earthX + radius + 5, earthY + radius + 5, 0xFF18364A);
        for (int dy = -radius; dy <= radius; dy++) {
            int halfWidth = (int) Math.floor(Math.sqrt(radius * radius - dy * dy));
            int shade = dy < -radius / 3 ? 0xFF3288C0 : 0xFF216DAA;
            graphics.fill(earthX - halfWidth, earthY + dy, earthX + halfWidth + 1, earthY + dy + 1, shade);
        }
        graphics.fill(earthX - radius / 2, earthY - radius / 3, earthX - radius / 7, earthY + radius / 8, 0xFF58A66C);
        graphics.fill(earthX - radius / 3, earthY + radius / 10, earthX - radius / 8, earthY + radius / 2, 0xFF4B9863);
        graphics.fill(earthX + radius / 7, earthY - radius / 2, earthX + radius / 2, earthY - radius / 5, 0xFF65AC6E);
        graphics.fill(earthX + radius / 5, earthY - radius / 8, earthX + radius / 2, earthY + radius / 4, 0xFF4B9863);
        graphics.fill(earthX - radius / 2, earthY - radius / 5, earthX - radius / 4, earthY - radius / 7, 0x99E6F5FF);
        graphics.fill(earthX + radius / 5, earthY + radius / 3, earthX + radius / 2, earthY + radius / 2, 0x88E6F5FF);
        graphics.fill(earthX - radius - 1, earthY - radius - 1, earthX + radius + 2, earthY - radius + 2, 0xFF9BDCF4);

        int shipX = earthX;
        int shipY = earthY - radius - 25;
        drawShipMarker(graphics, shipX - 3, shipY - 2);
        graphics.text(font, Component.translatable("gui.orbiscraft.pilot_seat.ship_above"),
                shipX + 15, shipY - 4, 0xFF8CEBFF, true);
        Component earth = Component.translatable("gui.orbiscraft.pilot_seat.earth");
        graphics.text(font, earth, earthX - font.width(earth) / 2, earthY + radius + 14, 0xFFE6F4FC, true);

        if (wide) {
            int panelX = layout.panelX() + layout.panelWidth() - 252;
            int panelY = layout.panelY() + 76;
            graphics.fill(panelX, panelY, panelX + 230, layout.panelY() + layout.panelHeight() - 104, 0x9B101F2D);
            graphics.fill(panelX, panelY, panelX + 2, layout.panelY() + layout.panelHeight() - 104, 0xFF31566B);
            graphics.text(font, Component.translatable("gui.orbiscraft.pilot_seat.ground_title"), panelX + 15, panelY + 18, 0xFFF0FAFF, true);
            graphics.text(font, Component.translatable("gui.orbiscraft.pilot_seat.ground_subtitle"), panelX + 15, panelY + 38, 0xFF9DC8D8, true);
            graphics.text(font, Component.translatable("gui.orbiscraft.pilot_seat.ground_description"), panelX + 15, panelY + 76, 0xFFCADBE5, true);
            graphics.text(font, Component.translatable("gui.orbiscraft.pilot_seat.ground_destination"), panelX + 15, panelY + 98, 0xFF8CEBFF, true);
        } else {
            graphics.text(font, Component.translatable("gui.orbiscraft.pilot_seat.ground_subtitle"),
                    layout.panelX() + 18, layout.panelY() + 58, 0xFF9DC8D8, true);
        }

        ButtonBounds button = launchButtonBounds(layout);
        graphics.fill(button.x() - 1, button.y() - 1, button.x() + button.width() + 1, button.y() + button.height() + 1, 0xFF5BBFD7);
        graphics.fill(button.x(), button.y(), button.x() + button.width(), button.y() + button.height(), 0xFF174D67);
        graphics.fill(button.x(), button.y(), button.x() + button.width(), button.y() + 3, 0xFF86E8F7);
        Component launch = Component.translatable("gui.orbiscraft.pilot_seat.launch");
        graphics.text(font, launch, button.x() + (button.width() - font.width(launch)) / 2, button.y() + 12, 0xFFFFFFFF, true);
    }

    private ButtonBounds launchButtonBounds(MapLayout layout) {
        int width = Math.min(220, layout.panelWidth() - 40);
        int height = 36;
        int x = layout.panelWidth() >= 520
                ? layout.panelX() + layout.panelWidth() - width - 28
                : layout.panelX() + (layout.panelWidth() - width) / 2;
        int y = layout.panelY() + layout.panelHeight() - height - 22;
        return new ButtonBounds(x, y, width, height);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!event.isLeftMouse()) {
            return super.mouseClicked(event, doubleClick);
        }

        MapLayout layout = createLayout(animationTime());
        double clickX = event.x();
        double clickY = event.y();

        if (map.groundLaunchAvailable()) {
            ButtonBounds button = launchButtonBounds(layout);
            if (clickX >= button.x() && clickX <= button.x() + button.width()
                    && clickY >= button.y() && clickY <= button.y() + button.height()) {
                PilotSeatMapClient.launchFromSeat();
                return true;
            }
            return super.mouseClicked(event, doubleClick);
        }

        // Moons are drawn before their parent planet, so test them first.
        for (int index = layout.moons().size() - 1; index >= 0; index--) {
            MoonNode moon = layout.moons().get(index);
            if (contains(clickX, clickY, moon.x(), moon.y(), 6)) {
                selectedBody = moon.moon().name();
                selectedMoon = true;
                return true;
            }
        }

        for (int index = layout.planets().size() - 1; index >= 0; index--) {
            PlanetNode planet = layout.planets().get(index);
            if (contains(clickX, clickY, planet.x(), planet.y(), planet.size() + 5)) {
                selectedBody = planet.planet().name();
                selectedMoon = false;
                return true;
            }
        }

        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void onClose() {
        PilotSeatMapClient.screenClosed();
        super.onClose();
    }

    private double animationTime() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level == null ? 0.0D : minecraft.level.getGameTime();
    }

    private MapLayout createLayout(double animationTime) {
        int panelWidth = Math.max(280, Math.min(780, width - 28));
        int panelHeight = Math.max(260, Math.min(500, height - 28));
        int panelX = (width - panelWidth) / 2;
        int panelY = (height - panelHeight) / 2;
        int mapAreaWidth = panelWidth - 238;
        int mapAreaHeight = panelHeight - 96;
        int centerX = panelX + 20 + mapAreaWidth / 2;
        int centerY = panelY + 70 + mapAreaHeight / 2;

        int maximumOrbit = map.planets().stream()
                .mapToInt(PilotSeatMapPayload.PlanetData::orbitRadius)
                .max().orElse(260);
        int maximumRadius = Math.max(24, Math.min(mapAreaWidth, mapAreaHeight) / 2 - 22);
        float orbitScale = maximumRadius / (float) Math.max(1, maximumOrbit);

        List<PlanetNode> planets = new ArrayList<>();
        List<MoonNode> moons = new ArrayList<>();
        for (int index = 0; index < map.planets().size(); index++) {
            PilotSeatMapPayload.PlanetData planet = map.planets().get(index);
            int orbitRadius = Math.max(18, Math.round(planet.orbitRadius() * orbitScale));
            double angle = animationTime
                    * (0.0065D / Math.sqrt(Math.max(1, planet.orbitRadius() / 100.0D)))
                    + index * 1.13D;
            int planetX = centerX + (int) Math.round(Math.cos(angle) * orbitRadius);
            int planetY = centerY + (int) Math.round(Math.sin(angle) * orbitRadius);
            int size = index == 0 ? 11 : (index == 2 ? 13 : 9);
            PlanetNode node = new PlanetNode(planet, planetX, planetY, size, orbitRadius, index);
            planets.add(node);

            for (int moonIndex = 0; moonIndex < planet.moons().size(); moonIndex++) {
                PilotSeatMapPayload.MoonData moon = planet.moons().get(moonIndex);
                int moonRadius = 7 + Math.max(3, Math.round(moon.orbitRadius() * 0.32F));
                double moonAngle = animationTime * 0.042D
                        + moonIndex * 1.8D + index * 0.63D;
                int moonX = planetX + (int) Math.round(Math.cos(moonAngle) * moonRadius);
                int moonY = planetY + (int) Math.round(Math.sin(moonAngle) * moonRadius);
                moons.add(new MoonNode(moon, planetX, planetY, moonX, moonY, moonRadius));
            }
        }

        return new MapLayout(panelX, panelY, panelWidth, panelHeight,
                centerX, centerY, planets, moons);
    }

    private static boolean contains(double mouseX, double mouseY, int centerX, int centerY, int radius) {
        double dx = mouseX - centerX;
        double dy = mouseY - centerY;
        return dx * dx + dy * dy <= (double) radius * radius;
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

    private record ButtonBounds(int x, int y, int width, int height) {
    }

    private record PlanetNode(
            PilotSeatMapPayload.PlanetData planet,
            int x,
            int y,
            int size,
            int orbitRadius,
            int index
    ) {
    }

    private record MoonNode(
            PilotSeatMapPayload.MoonData moon,
            int parentX,
            int parentY,
            int x,
            int y,
            int orbitRadius
    ) {
    }

    private record MapLayout(
            int panelX,
            int panelY,
            int panelWidth,
            int panelHeight,
            int centerX,
            int centerY,
            List<PlanetNode> planets,
            List<MoonNode> moons
    ) {
    }
}
