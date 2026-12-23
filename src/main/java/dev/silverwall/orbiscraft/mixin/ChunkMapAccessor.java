package dev.silverwall.orbiscraft.mixin;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Schedules the normal chunk serializer for one known modified chunk. */
@Mixin(ChunkMap.class)
public interface ChunkMapAccessor {
    @Invoker("save")
    boolean orbiscraft$saveChunk(ChunkAccess chunk);
}
