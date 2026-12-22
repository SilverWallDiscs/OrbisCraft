package dev.silverwall.nocraftsky.world;

/**
 * Types of planets with different terrain characteristics.
 * Phase 7 will add distinct generation for each type.
 */
public enum PlanetType {
    TERRAN,   // Earth-like: hills, rivers, trees
    DESERT,   // Dunes, no water, sandstone
    ICE,      // Snow, ice spikes, frozen ocean
    VOLCANIC, // Lava lakes, obsidian, blackstone
    OCEAN     // Deep water, small islands
}
