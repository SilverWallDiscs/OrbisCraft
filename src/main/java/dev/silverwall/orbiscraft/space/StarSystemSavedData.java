package dev.silverwall.orbiscraft.space;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.silverwall.orbiscraft.OrbisCraft;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Persistent, seed-derived star-system catalogue used by the navigation map.
 *
 * The catalogue contains map metadata only: it does not create dimensions,
 * chunks, or structures. This keeps galaxy generation cheap and lets later
 * map/landing features materialize destinations independently.
 */
public final class StarSystemSavedData extends SavedData {
    public static final int GENERATOR_VERSION = 1;
    public static final int SYSTEM_COUNT = 24;

    private static final int MAP_RADIUS = 32;
    private static final int MIN_SYSTEM_DISTANCE_SQUARED = 25;
    private static final String[] NAME_PREFIXES = {
            "Astra", "Vela", "Nora", "Ely", "Cyr", "Orion",
            "Lyra", "Caeli", "Tauri", "Nova", "Arca", "Auri"
    };
    private static final String[] NAME_SUFFIXES = {
            "ria", "nus", "bor", "th", "ara", "is",
            "ion", "ora", "eus", "arae", "on", "eth"
    };
    private static final String[] STAR_CLASSES = {"M", "K", "G", "F", "A"};

    private static final Codec<Moon> MOON_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(Moon::id),
            Codec.STRING.fieldOf("name").forGetter(Moon::name),
            Codec.INT.fieldOf("orbit_index").forGetter(Moon::orbitIndex),
            Codec.INT.fieldOf("orbit_radius").forGetter(Moon::orbitRadius)
    ).apply(instance, Moon::new));

    private static final Codec<Planet> PLANET_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(Planet::id),
            Codec.STRING.fieldOf("name").forGetter(Planet::name),
            Codec.INT.fieldOf("orbit_index").forGetter(Planet::orbitIndex),
            Codec.INT.fieldOf("orbit_radius").forGetter(Planet::orbitRadius),
            MOON_CODEC.listOf().optionalFieldOf("moons", List.<Moon>of()).forGetter(Planet::moons)
    ).apply(instance, Planet::new));

    private static final Codec<StarSystem> STAR_SYSTEM_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(StarSystem::id),
            Codec.STRING.fieldOf("name").forGetter(StarSystem::name),
            Codec.INT.fieldOf("map_x").forGetter(StarSystem::mapX),
            Codec.INT.fieldOf("map_z").forGetter(StarSystem::mapZ),
            Codec.STRING.fieldOf("star_class").forGetter(StarSystem::starClass),
            PLANET_CODEC.listOf().optionalFieldOf("planets", List.<Planet>of()).forGetter(StarSystem::planets)
    ).apply(instance, StarSystem::new));

    private static final Codec<StarSystemSavedData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("generated", false).forGetter(data -> data.generated),
            Codec.LONG.optionalFieldOf("world_seed", 0L).forGetter(data -> data.worldSeed),
            Codec.INT.optionalFieldOf("generator_version", 0).forGetter(data -> data.generatorVersion),
            STAR_SYSTEM_CODEC.listOf().optionalFieldOf("systems", List.<StarSystem>of())
                    .forGetter(data -> data.systems)
    ).apply(instance, StarSystemSavedData::new));

    private static final SavedDataType<StarSystemSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(OrbisCraft.MOD_ID, "star_systems"),
            StarSystemSavedData::new,
            CODEC,
            null
    );

    private boolean generated;
    private long worldSeed;
    private int generatorVersion;
    private List<StarSystem> systems;

    public StarSystemSavedData() {
        this(false, 0L, 0, List.of());
    }

    private StarSystemSavedData(
            boolean generated,
            long worldSeed,
            int generatorVersion,
            List<StarSystem> systems
    ) {
        this.generated = generated;
        this.worldSeed = worldSeed;
        this.generatorVersion = Math.max(0, generatorVersion);
        this.systems = List.copyOf(systems);
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> initialize(server));
    }

    public static StarSystemSavedData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /**
     * Generates the catalogue once per world seed and generator version, then
     * persists it immediately. Existing catalogues survive normal restarts.
     */
    public static StarSystemSavedData initialize(MinecraftServer server) {
        StarSystemSavedData data = get(server);
        long seed = server.overworld().getSeed();
        if (!data.generated || data.worldSeed != seed
                || data.generatorVersion != GENERATOR_VERSION
                || data.systems.size() != SYSTEM_COUNT) {
            data.generate(seed);
            server.getDataStorage().saveAndJoin();
            OrbisCraft.LOGGER.info(
                    "Generated {} star systems from world seed {} (catalogue generator v{}).",
                    data.systems.size(),
                    seed,
                    GENERATOR_VERSION
            );
        }
        return data;
    }

    private void generate(long seed) {
        this.worldSeed = seed;
        this.generatorVersion = GENERATOR_VERSION;
        this.systems = generateSystems(seed);
        this.generated = true;
        setDirty();
    }

    private static List<StarSystem> generateSystems(long seed) {
        List<StarSystem> generatedSystems = new ArrayList<>(SYSTEM_COUNT);
        Set<String> names = new HashSet<>();
        names.add("Sol");
        generatedSystems.add(homeSystem());

        for (int index = 1; index < SYSTEM_COUNT; index++) {
            String name = generatedName(seed, index, names);
            int[] coordinates = findCoordinates(seed, index, generatedSystems);
            long systemSalt = sample(seed, index, 73);
            String starClass = STAR_CLASSES[bounded(systemSalt, STAR_CLASSES.length)];
            generatedSystems.add(generateSystem(seed, index, name,
                    coordinates[0], coordinates[1], starClass));
        }
        return List.copyOf(generatedSystems);
    }

    private static StarSystem homeSystem() {
        Moon luna = new Moon("system-000-planet-001-moon-001", "Luna", 1, 12);
        Moon io = new Moon("system-000-planet-003-moon-001", "Io", 1, 10);
        Moon europa = new Moon("system-000-planet-003-moon-002", "Europa", 2, 18);
        Moon ganymede = new Moon("system-000-planet-003-moon-003", "Ganymede", 3, 26);

        List<Planet> planets = List.of(
                new Planet("system-000-planet-001", "Terra", 1, 100, List.of(luna)),
                new Planet("system-000-planet-002", "Mars", 2, 160, List.of()),
                new Planet("system-000-planet-003", "Jupiter", 3, 260,
                        List.of(io, europa, ganymede))
        );
        return new StarSystem("system-000", "Sol", 0, 0, "G", planets);
    }

    private static StarSystem generateSystem(
            long seed,
            int index,
            String name,
            int mapX,
            int mapZ,
            String starClass
    ) {
        int planetCount = 2 + bounded(sample(seed, index, 101), 5);
        List<Planet> planets = new ArrayList<>(planetCount);
        for (int planetIndex = 1; planetIndex <= planetCount; planetIndex++) {
            String planetId = String.format(Locale.ROOT,
                    "system-%03d-planet-%03d", index, planetIndex);
            String planetName = name + " " + romanNumeral(planetIndex);
            int orbitRadius = 70 + planetIndex * 62
                    + bounded(sample(seed, index, 200 + planetIndex), 31);
            int moonCount = bounded(sample(seed, index, 300 + planetIndex), 4);
            List<Moon> moons = new ArrayList<>(moonCount);
            for (int moonIndex = 1; moonIndex <= moonCount; moonIndex++) {
                String moonId = planetId + "-moon-" + String.format(Locale.ROOT, "%03d", moonIndex);
                String moonName = planetName + " " + (char) ('a' + moonIndex - 1);
                int moonOrbitRadius = 8 + moonIndex * 6
                        + bounded(sample(seed, index, 400 + planetIndex * 8 + moonIndex), 9);
                moons.add(new Moon(moonId, moonName, moonIndex, moonOrbitRadius));
            }
            planets.add(new Planet(planetId, planetName, planetIndex, orbitRadius, moons));
        }

        return new StarSystem(
                String.format(Locale.ROOT, "system-%03d", index),
                name,
                mapX,
                mapZ,
                starClass,
                planets
        );
    }

    private static String generatedName(long seed, int index, Set<String> usedNames) {
        for (int attempt = 0; attempt < 64; attempt++) {
            long value = sample(seed, index, 500 + attempt);
            String candidate = NAME_PREFIXES[bounded(value, NAME_PREFIXES.length)]
                    + NAME_SUFFIXES[bounded(mix64(value), NAME_SUFFIXES.length)];
            if (usedNames.add(candidate)) {
                return candidate;
            }
        }

        String fallback = "Sector " + index;
        usedNames.add(fallback);
        return fallback;
    }

    private static int[] findCoordinates(long seed, int index, List<StarSystem> existing) {
        for (int attempt = 0; attempt < 1024; attempt++) {
            long value = sample(seed, index, 1000 + attempt);
            int x = bounded(value, MAP_RADIUS * 2 + 1) - MAP_RADIUS;
            int z = bounded(mix64(value), MAP_RADIUS * 2 + 1) - MAP_RADIUS;
            if (x == 0 && z == 0) {
                continue;
            }

            boolean separated = true;
            for (StarSystem system : existing) {
                int dx = x - system.mapX();
                int dz = z - system.mapZ();
                if (dx * dx + dz * dz < MIN_SYSTEM_DISTANCE_SQUARED) {
                    separated = false;
                    break;
                }
            }
            if (separated) {
                return new int[] {x, z};
            }
        }

        // Deterministic fallback; the 65x65 grid makes this path practically unreachable.
        return new int[] {MAP_RADIUS + index, -MAP_RADIUS};
    }

    private static String romanNumeral(int value) {
        return switch (value) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> "VI";
        };
    }

    private static long sample(long seed, int systemIndex, int salt) {
        long value = seed
                ^ (0x9E3779B97F4A7C15L * (systemIndex + 1L))
                ^ (0xD1B54A32D192ED03L * (salt + 1L));
        return mix64(value);
    }

    private static long mix64(long value) {
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }

    private static int bounded(long value, int bound) {
        return (int) Long.remainderUnsigned(value, bound);
    }

    public boolean isGenerated() {
        return generated;
    }

    public long worldSeed() {
        return worldSeed;
    }

    public int generatorVersion() {
        return generatorVersion;
    }

    public List<StarSystem> systems() {
        return systems;
    }

    public StarSystem system(int index) {
        return index < 0 || index >= systems.size() ? null : systems.get(index);
    }

    public boolean verifyDeterminism() {
        return generated
                && generatorVersion == GENERATOR_VERSION
                && systems.equals(generateSystems(worldSeed));
    }

    public int planetCount() {
        return systems.stream().mapToInt(system -> system.planets().size()).sum();
    }

    public int moonCount() {
        return systems.stream()
                .flatMap(system -> system.planets().stream())
                .mapToInt(planet -> planet.moons().size())
                .sum();
    }

    public record StarSystem(
            String id,
            String name,
            int mapX,
            int mapZ,
            String starClass,
            List<Planet> planets
    ) {
        public StarSystem {
            planets = List.copyOf(planets);
        }

        public int moonCount() {
            return planets.stream().mapToInt(planet -> planet.moons().size()).sum();
        }
    }

    public record Planet(
            String id,
            String name,
            int orbitIndex,
            int orbitRadius,
            List<Moon> moons
    ) {
        public Planet {
            moons = List.copyOf(moons);
        }
    }

    public record Moon(
            String id,
            String name,
            int orbitIndex,
            int orbitRadius
    ) {
    }
}
