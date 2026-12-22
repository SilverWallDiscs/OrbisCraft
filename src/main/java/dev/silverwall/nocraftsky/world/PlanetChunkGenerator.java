package dev.silverwall.nocraftsky.world;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.silverwall.nocraftsky.config.NoCraftsSkyConfig;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.VerticalBlockSample;
import net.minecraft.world.gen.noise.NoiseConfig;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Custom ChunkGenerator that produces multiple finite square planets.
 * Chunks outside all planet boundaries are filled with air (void).
 */
public class PlanetChunkGenerator extends ChunkGenerator {

    public static final MapCodec<PlanetChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
            ).apply(instance, PlanetChunkGenerator::new)
    );

    private final int planetSize;

    public PlanetChunkGenerator(BiomeSource biomeSource) {
        super(biomeSource);
        this.planetSize = NoCraftsSkyConfig.getInstance().planetSize;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> getCodec() {
        return CODEC;
    }

    @Override
    public void carve(ChunkRegion chunkRegion, long seed, NoiseConfig noiseConfig, BiomeAccess biomeAccess,
                      StructureAccessor structureAccessor, Chunk chunk, GenerationStep.Carver carverStep) {
        // No carving — simple solid planet for now
    }

    @Override
    public void buildSurface(ChunkRegion region, StructureAccessor structures, NoiseConfig noiseConfig, Chunk chunk) {
        // Surface is built in generateNoise
    }

    @Override
    public void populateEntities(ChunkRegion region) {
        // No custom entity spawning yet
    }

    @Override
    public int getWorldHeight() {
        return 384; // MC 1.21.1 default: -64 to 320
    }

    @Override
    public CompletableFuture<Chunk> populateNoise(Blender blender, NoiseConfig noiseConfig,
                                                   StructureAccessor structureAccessor, Chunk chunk) {
        return CompletableFuture.supplyAsync(() -> {
            generateNoise(chunk);
            return chunk;
        });
    }

    @Override
    public int getSeaLevel() {
        return 63;
    }

    @Override
    public int getMinimumY() {
        return -64;
    }

    @Override
    public int getHeight(int x, int z, Heightmap.Type heightmap, HeightLimitView world, NoiseConfig noiseConfig) {
        Planet planet = PlanetRegistry.getPlanetAt(x, z);
        if (planet == null) {
            return world.getBottomY(); // void
        }
        // Simple heightmap: flat at y=64 for now
        return 64;
    }

    @Override
    public VerticalBlockSample getColumnSample(int x, int z, HeightLimitView world, NoiseConfig noiseConfig) {
        BlockState[] column = new BlockState[world.getHeight()];
        
        Planet planet = PlanetRegistry.getPlanetAt(x, z);
        if (planet == null) {
            // Outside all planets: fill with air
            for (int i = 0; i < column.length; i++) {
                column[i] = Blocks.AIR.getDefaultState();
            }
        } else {
            // Simple terrain: bedrock, stone, grass
            for (int y = 0; y < column.length; y++) {
                int worldY = world.getBottomY() + y;
                if (worldY == world.getBottomY()) {
                    column[y] = Blocks.BEDROCK.getDefaultState();
                } else if (worldY < 63) {
                    column[y] = Blocks.STONE.getDefaultState();
                } else if (worldY == 63) {
                    column[y] = Blocks.GRASS_BLOCK.getDefaultState();
                } else {
                    column[y] = Blocks.AIR.getDefaultState();
                }
            }
        }
        return new VerticalBlockSample(world.getBottomY(), column);
    }

    @Override
    public void getDebugHudText(List<String> text, NoiseConfig noiseConfig, BlockPos pos) {
        text.add("NoCraftsSky: PlanetChunkGenerator");
        Planet planet = PlanetRegistry.getPlanetAt(pos.getX(), pos.getZ());
        if (planet != null) {
            text.add("Planet: " + planet.getId() + " (" + planet.getType() + ")");
            BlockPos local = planet.worldToLocal(pos.getX(), pos.getZ());
            text.add("Local coords: " + local.getX() + ", " + local.getZ());
        } else {
            text.add("Planet: VOID (between planets)");
        }
    }

    // --- Internal helpers ---

    /**
     * Generate terrain for one chunk.
     */
    private void generateNoise(Chunk chunk) {
        ChunkPos chunkPos = chunk.getPos();
        int chunkX = chunkPos.x;
        int chunkZ = chunkPos.z;

        // Chunk coordinates to world coordinates
        int startX = chunkX << 4;
        int startZ = chunkZ << 4;

        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int worldX = startX + localX;
                int worldZ = startZ + localZ;

                // Check which planet this position belongs to
                Planet planet = PlanetRegistry.getPlanetAt(worldX, worldZ);
                if (planet == null) {
                    // Outside all planet boundaries: leave as air (void)
                    continue;
                }

                // Simple flat planet: bedrock at bottom, stone up to y=62, grass at 63
                // Phase 7 will add procedural generation based on planet.getType() and planet.getSeed()
                BlockPos.Mutable pos = new BlockPos.Mutable(localX, 0, localZ);

                for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++) {
                    pos.setY(y);
                    BlockState state;

                    if (y == chunk.getBottomY()) {
                        state = Blocks.BEDROCK.getDefaultState();
                    } else if (y < 63) {
                        state = Blocks.STONE.getDefaultState();
                    } else if (y == 63) {
                        state = Blocks.GRASS_BLOCK.getDefaultState();
                    } else {
                        state = Blocks.AIR.getDefaultState();
                    }

                    chunk.setBlockState(pos, state, false);
                }
            }
        }

        // Mark heightmaps
        Heightmap.populateHeightmaps(chunk, java.util.EnumSet.of(
                Heightmap.Type.MOTION_BLOCKING,
                Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                Heightmap.Type.OCEAN_FLOOR,
                Heightmap.Type.WORLD_SURFACE
        ));
    }
}
