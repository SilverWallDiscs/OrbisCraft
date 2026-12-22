package dev.silverwall.nocraftsky.world;

import dev.silverwall.nocraftsky.NoCraftsSkyMod;
import dev.silverwall.nocraftsky.config.NoCraftsSkyConfig;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/**
 * Registry of all planets in the No Crafts Sky universe.
 * Loaded from config or generated procedurally.
 */
public class PlanetRegistry {
    private static final Map<String, Planet> PLANETS = new LinkedHashMap<>();
    private static boolean initialized = false;

    public static void initialize() {
        if (initialized) {
            return;
        }

        NoCraftsSkyConfig config = NoCraftsSkyConfig.getInstance();
        int planetSize = config.planetSize;
        int distance = config.interplanetaryDistance;

        // Create default planets
        // Planet A at origin (0, 0)
        PLANETS.put("planet_a", new Planet(
                "planet_a",
                new BlockPos(0, 0, 0),
                planetSize,
                1234567890L,
                PlanetType.TERRAN
        ));

        // Planet B at (distance, distance)
        PLANETS.put("planet_b", new Planet(
                "planet_b",
                new BlockPos(distance, 0, distance),
                planetSize,
                9876543210L,
                PlanetType.DESERT
        ));

        // Planet C at (distance * 2, 0) — creates a triangle layout
        PLANETS.put("planet_c", new Planet(
                "planet_c",
                new BlockPos(distance * 2, 0, 0),
                planetSize,
                5555555555L,
                PlanetType.ICE
        ));

        initialized = true;
        NoCraftsSkyMod.LOGGER.info("[NoCraftsSky] Initialized {} planets", PLANETS.size());
        PLANETS.values().forEach(p -> NoCraftsSkyMod.LOGGER.info("  - {}", p));
    }

    /**
     * Find which planet contains the given world coordinates.
     * Returns null if the position is in void space between planets.
     */
    public static Planet getPlanetAt(int x, int z) {
        for (Planet planet : PLANETS.values()) {
            if (planet.contains(x, z)) {
                return planet;
            }
        }
        return null;
    }

    /**
     * Get a planet by its ID.
     */
    public static Planet getPlanet(String id) {
        return PLANETS.get(id);
    }

    /**
     * Get all registered planets.
     */
    public static Collection<Planet> getAllPlanets() {
        return Collections.unmodifiableCollection(PLANETS.values());
    }

    /**
     * Register a new planet (for future dynamic planet creation).
     */
    public static void registerPlanet(Planet planet) {
        PLANETS.put(planet.getId(), planet);
        NoCraftsSkyMod.LOGGER.info("[NoCraftsSky] Registered new planet: {}", planet);
    }

    /**
     * Clear all planets (for testing or reloading).
     */
    public static void clear() {
        PLANETS.clear();
        initialized = false;
    }
}
