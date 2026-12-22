package dev.silverwall.nocraftsky.world;

import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;

import java.util.concurrent.CompletableFuture;

/**
 * Utilities for pre-loading chunks before teleportation.
 */
public class ChunkLoadingHelper {

    /**
     * Pre-load a chunk and its immediate neighbors (3x3 grid) to avoid black screen on teleport.
     * 
     * @param world The server world
     * @param chunkX Chunk X coordinate
     * @param chunkZ Chunk Z coordinate
     * @return CompletableFuture that completes when chunks are loaded
     */
    public static CompletableFuture<Void> preloadChunksAround(ServerWorld world, int chunkX, int chunkZ) {
        CompletableFuture<?>[] futures = new CompletableFuture[9];
        int index = 0;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = chunkX + dx;
                int z = chunkZ + dz;
                ChunkPos pos = new ChunkPos(x, z);
                
                futures[index++] = world.getChunkManager()
                        .getChunkFutureSyncOnMainThread(x, z, net.minecraft.world.chunk.ChunkStatus.FULL, true)
                        .thenAccept(either -> {
                            // Chunk is now loaded
                        });
            }
        }

        return CompletableFuture.allOf(futures);
    }

    /**
     * Synchronously force-load a single chunk. Use sparingly.
     */
    public static WorldChunk forceLoadChunk(ServerWorld world, int chunkX, int chunkZ) {
        return world.getChunk(chunkX, chunkZ);
    }
}
