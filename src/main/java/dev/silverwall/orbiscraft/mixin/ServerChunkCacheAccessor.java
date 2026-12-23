package dev.silverwall.orbiscraft.mixin;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes the region writer so ship transfers can await disk I/O asynchronously. */
@Mixin(ServerChunkCache.class)
public interface ServerChunkCacheAccessor {
    @Accessor("chunkMap")
    ChunkMap orbiscraft$getChunkMap();
}
