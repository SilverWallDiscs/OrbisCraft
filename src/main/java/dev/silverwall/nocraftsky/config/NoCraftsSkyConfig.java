package dev.silverwall.nocraftsky.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Configuration for No Crafts Sky.
 * Saved to and loaded from config/nocraftsky.json.
 */
public class NoCraftsSkyConfig {

    // --- Fields (all serialized by Gson) ---

    /** Side length of one planet in blocks. Must be a power of 2 for chunk alignment. */
    public int planetSize = 4096;

    /** Y level above which the player is considered to be in space. */
    public int spaceStartY = 320;

    /** Number of planets in one galaxy cluster. */
    public int galaxyRadius = 3;

    /** Distance between planet origins in blocks. Must be > planetSize. */
    public int interplanetaryDistance = 200000;

    /** Oxygen drain rate in ticks per point (20 ticks = 1 second). */
    public int oxygenDrainRateTicks = 40;

    /** Gravity multiplier applied above spaceStartY (1.0 = normal, 0.1 = very low). */
    public double spaceGravityMultiplier = 0.08;

    // --- Static helpers ---

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String CONFIG_FILE = "nocraftsky.json";

    private static NoCraftsSkyConfig instance;

    public static NoCraftsSkyConfig getInstance() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    private static NoCraftsSkyConfig load() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE);

        if (Files.exists(configPath)) {
            try (Reader reader = Files.newBufferedReader(configPath)) {
                NoCraftsSkyConfig loaded = GSON.fromJson(reader, NoCraftsSkyConfig.class);
                if (loaded != null) {
                    return loaded;
                }
            } catch (IOException e) {
                System.err.println("[NoCraftsSky] Failed to read config, using defaults: " + e.getMessage());
            }
        }

        // Write defaults so the user can edit them
        NoCraftsSkyConfig defaults = new NoCraftsSkyConfig();
        defaults.save(configPath);
        return defaults;
    }

    public void save(Path configPath) {
        try (Writer writer = Files.newBufferedWriter(configPath)) {
            GSON.toJson(this, writer);
        } catch (IOException e) {
            System.err.println("[NoCraftsSky] Failed to write config: " + e.getMessage());
        }
    }

    @Override
    public String toString() {
        return "planetSize=" + planetSize
                + ", spaceStartY=" + spaceStartY
                + ", galaxyRadius=" + galaxyRadius
                + ", interplanetaryDistance=" + interplanetaryDistance;
    }
}
