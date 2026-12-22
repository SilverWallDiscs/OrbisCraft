package dev.silverwall.nocraftsky.world;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Tracks which planet/sector a player is currently in.
 * Stored in player NBT data.
 */
public class SectorTracker {
    private static final String NBT_KEY = "NoCraftsSky_CurrentPlanet";

    /**
     * Get the planet the player is currently on.
     * Returns null if the player is in void space.
     */
    public static Planet getCurrentPlanet(ServerPlayerEntity player) {
        NbtCompound nbt = player.writeNbt(new NbtCompound());
        String planetId = nbt.getString(NBT_KEY);

        if (planetId.isEmpty()) {
            // Not set yet — calculate from position
            Planet planet = PlanetRegistry.getPlanetAt(
                    (int) Math.floor(player.getX()),
                    (int) Math.floor(player.getZ())
            );
            if (planet != null) {
                setCurrentPlanet(player, planet);
            }
            return planet;
        }

        return PlanetRegistry.getPlanet(planetId);
    }

    /**
     * Set the player's current planet.
     */
    public static void setCurrentPlanet(ServerPlayerEntity player, Planet planet) {
        NbtCompound nbt = player.writeNbt(new NbtCompound());
        if (planet != null) {
            nbt.putString(NBT_KEY, planet.getId());
        } else {
            nbt.remove(NBT_KEY);
        }
        player.readNbt(nbt);
    }

    /**
     * Update the player's sector based on their current position.
     * Returns true if the sector changed.
     */
    public static boolean updateSector(ServerPlayerEntity player) {
        Planet currentPlanet = getCurrentPlanet(player);
        Planet actualPlanet = PlanetRegistry.getPlanetAt(
                (int) Math.floor(player.getX()),
                (int) Math.floor(player.getZ())
        );

        if (currentPlanet != actualPlanet) {
            setCurrentPlanet(player, actualPlanet);
            return true;
        }

        return false;
    }
}
