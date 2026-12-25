package dev.silverwall.orbiscraft.client;

import java.util.ArrayList;
import java.util.List;

import dev.silverwall.orbiscraft.network.PilotSeatMapPayload;
import dev.silverwall.orbiscraft.space.OrbitalModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Interactive cockpit map. Using a real Screen releases the captured game
 * mouse, shows the pointer, and routes clicks to planets and moons.
 */
public final class PilotSeatMapScreen extends Screen {
    private static final int[] PLANET_COLORS = {
            0xFF5EA7D8, 0xFFCF7558, 0xFFD2B17A, 0xFF9EACB8,
            0xFFB7A1D7, 0xFF79B6A3, 0xFFD39C62, 0xFF9B9FCB
    };

    private static final Identifier SUN_TEXTURE = planetTexture("sun");
    private static final Identifier EARTH_TEXTURE = planetTexture("earth");
    private static final Identifier MOON_TEXTURE = planetTexture("moon");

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

        drawBody(graphics, SUN_TEXTURE, layout.centerX(), layout.centerY(), 22, 0xFFFFFFFF);
        graphics.text(font, Component.literal("SOL"),
                layout.centerX() + 13, layout.centerY() - 5, 0xFFFFD994, true);

        for (MoonNode moon : layout.moons()) {
            drawDottedOrbit(graphics, moon.parentX(), moon.parentY(),
                    moon.orbitRadius(), 0x8A91AFC4, 8);

            if (selectedMoon && selectedBody.equals(moon.moon().name())) {
                graphics.fill(moon.x() - 5, moon.y() - 5,
                        moon.x() + 6, moon.y() + 6, 0xFF5BE2F6);
            }
            drawBody(graphics, MOON_TEXTURE, moon.x(), moon.y(), 7, 0xFFFFFFFF);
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

            // Only Terra has its own art; the other planets reuse the moon tinted.
            boolean terra = planet.planet().name().equalsIgnoreCase("Terra");
            drawBody(graphics, terra ? EARTH_TEXTURE : MOON_TEXTURE,
                    planet.x(), planet.y(), planet.size() + 2, terra ? 0xFFFFFFFF : color);
            graphics.text(font, Component.literal(planet.planet().name()),
                    planet.x() + half + 4, planet.y() + half + 1, 0xFFE2EDF4, true);
        }

        OrbitalModel.Course course = ShipCourseClient.course(Minecraft.getInstance());
        OrbitalModel.Vec ship = OrbitalModel.shipPosition(course, animationTime);
        int shipX = layout.centerX() + (int) Math.round(ship.x() * layout.scale());
        int shipY = layout.centerY() + (int) Math.round(ship.z() * layout.scale());
        // Cerca de un cuerpo el marcador se separa para no quedar tapado.
        if (!course.travelling(animationTime) && course.to().body() != null) {
            OrbitalModel.Body body = course.to().body();
            OrbitalModel.Vec centre = OrbitalModel.position(body, animationTime);
            OrbitalModel.Vec out = ship.sub(centre).normalize();
            shipX = layout.centerX() + (int) Math.round(centre.x() * layout.scale() + out.x() * 14);
            shipY = layout.centerY() + (int) Math.round(centre.z() * layout.scale() + out.z() * 14);
        }
        drawShipMarker(graphics, shipX - 3, shipY - 2);
        graphics.text(font, Component.translatable("hud.orbiscraft.map.ship"),
                shipX + 8, shipY - 4, 0xFF8CEBFF, true);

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
        drawBody(graphics, EARTH_TEXTURE, earthX, earthY, radius * 2, 0xFFFFFFFF);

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

        // Las lunas van primero porque quedan encima de su planeta.
        for (int index = layout.moons().size() - 1; index >= 0; index--) {
            MoonNode moon = layout.moons().get(index);
            if (contains(clickX, clickY, moon.x(), moon.y(), 5)) {
                return setCourse(moon.moon().name());
            }
        }
        for (int index = layout.planets().size() - 1; index >= 0; index--) {
            PlanetNode planet = layout.planets().get(index);
            if (contains(clickX, clickY, planet.x(), planet.y(), planet.size() / 2 + 3)) {
                return setCourse(planet.planet().name());
            }
        }
        if (contains(clickX, clickY, layout.centerX(), layout.centerY(), 12)) {
            return setCourse("Sol");
        }

        // Cualquier otro punto del mapa (no el panel de información) es un destino libre.
        if (clickX > layout.panelX() + 8 && clickX < layout.panelX() + layout.panelWidth() - 232
                && clickY > layout.panelY() + 44
                && clickY < layout.panelY() + layout.panelHeight() - 48) {
            double x = (clickX - layout.centerX()) / layout.scale();
            double z = (clickY - layout.centerY()) / layout.scale();
            if (Math.hypot(x, z) <= 320) {
                ShipCourseClient.travel(OrbitalModel.Place.point(x, z));
                onClose();
                return true;
            }
        }

        return super.mouseClicked(event, doubleClick);
    }

    private boolean setCourse(String name) {
        for (OrbitalModel.Body body : OrbitalModel.Body.values()) {
            if (body.label.equalsIgnoreCase(name)) {
                ShipCourseClient.travel(OrbitalModel.Place.orbit(body));
                onClose();
                return true;
            }
        }
        return false;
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
            OrbitalModel.Vec at = OrbitalModel.position(modelBody(planet.name()), animationTime);
            int planetX = centerX + (int) Math.round(at.x() * orbitScale);
            int planetY = centerY + (int) Math.round(at.z() * orbitScale);
            int size = index == 0 ? 11 : (index == 2 ? 13 : 9);
            PlanetNode node = new PlanetNode(planet, planetX, planetY, size, orbitRadius, index);
            planets.add(node);

            for (int moonIndex = 0; moonIndex < planet.moons().size(); moonIndex++) {
                PilotSeatMapPayload.MoonData moon = planet.moons().get(moonIndex);
                int moonRadius = 7 + Math.max(3, Math.round(moon.orbitRadius() * 0.32F));
                OrbitalModel.Body moonBody = modelBody(moon.name());
                OrbitalModel.Vec local = OrbitalModel.position(moonBody, animationTime)
                        .sub(OrbitalModel.position(moonBody.parent, animationTime)).normalize();
                int moonX = planetX + (int) Math.round(local.x() * moonRadius);
                int moonY = planetY + (int) Math.round(local.z() * moonRadius);
                moons.add(new MoonNode(moon, planetX, planetY, moonX, moonY, moonRadius));
            }
        }

        return new MapLayout(panelX, panelY, panelWidth, panelHeight,
                centerX, centerY, orbitScale, planets, moons);
    }

    private static OrbitalModel.Body modelBody(String name) {
        for (OrbitalModel.Body body : OrbitalModel.Body.values()) {
            if (body.label.equalsIgnoreCase(name)) return body;
        }
        return OrbitalModel.Body.TERRA;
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

    private static Identifier planetTexture(String name) {
        return Identifier.fromNamespaceAndPath(
                "orbiscraft", "textures/environment/planets/" + name + ".png");
    }

    /** Draws a 64x64 planet asset; its body covers the central 48x48 pixels. */
    private static void drawBody(
            GuiGraphicsExtractor graphics, Identifier texture,
            int centerX, int centerY, int bodySize, int tint
    ) {
        int size = Math.round(bodySize * 4.0F / 3.0F);
        graphics.blit(GuiPipeline.TEXTURED, texture,
                centerX - size / 2, centerY - size / 2, 0.0F, 0.0F,
                size, size, 64, 64, 64, 64, tint);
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
            float scale,
            List<PlanetNode> planets,
            List<MoonNode> moons
    ) {
    }
}
