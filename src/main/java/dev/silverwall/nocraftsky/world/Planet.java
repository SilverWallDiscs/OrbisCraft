package dev.silverwall.nocraftsky.world;

import net.minecraft.util.math.BlockPos;

/**
 * Represents one planet in the No Crafts Sky universe.
 */
public class Planet {
    private final String id;
    private final BlockPos origin;
    private final int size;
    private final long seed;
    private final PlanetType type;

    public Planet(String id, BlockPos origin, int size, long seed, PlanetType type) {
        this.id = id;
        this.origin = origin;
        this.size = size;
        this.seed = seed;
        this.type = type;
    }

    public String getId() {
        return id;
    }

    public BlockPos getOrigin() {
        return origin;
    }

    public int getSize() {
        return size;
    }

    public long getSeed() {
        return seed;
    }

    public PlanetType getType() {
        return type;
    }

    /**
     * Check if the given world coordinates are inside this planet's boundary.
     */
    public boolean contains(int x, int z) {
        int localX = x - origin.getX();
        int localZ = z - origin.getZ();
        return localX >= 0 && localX < size && localZ >= 0 && localZ < size;
    }

    /**
     * Convert world coordinates to local planet coordinates (0 to size-1).
     */
    public BlockPos worldToLocal(int x, int z) {
        return new BlockPos(x - origin.getX(), 0, z - origin.getZ());
    }

    /**
     * Convert local planet coordinates to world coordinates.
     */
    public BlockPos localToWorld(int localX, int localZ) {
        return new BlockPos(origin.getX() + localX, 0, origin.getZ() + localZ);
    }

    /**
     * Calculate wrap-around position within this planet's boundary.
     * Returns null if the position is not near a boundary.
     */
    public BlockPos wrapAround(double x, double z) {
        int localX = (int) Math.floor(x) - origin.getX();
        int localZ = (int) Math.floor(z) - origin.getZ();

        boolean wrapped = false;
        int newLocalX = localX;
        int newLocalZ = localZ;

        if (localX < 0) {
            newLocalX = size + (localX % size);
            wrapped = true;
        } else if (localX >= size) {
            newLocalX = localX % size;
            wrapped = true;
        }

        if (localZ < 0) {
            newLocalZ = size + (localZ % size);
            wrapped = true;
        } else if (localZ >= size) {
            newLocalZ = localZ % size;
            wrapped = true;
        }

        if (wrapped) {
            return new BlockPos(origin.getX() + newLocalX, 0, origin.getZ() + newLocalZ);
        }

        return null; // No wrap needed
    }

    @Override
    public String toString() {
        return "Planet{" +
                "id='" + id + '\'' +
                ", origin=" + origin +
                ", size=" + size +
                ", type=" + type +
                '}';
    }
}
