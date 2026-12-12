package io.github.mbarneto.civsim.land;

import io.github.mbarneto.civsim.Engine;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

public final class WorldGenerationLand implements Land {
    private record TreesOfBiomes(TagKey<Biome> biomes, int treesPerCell) {}

    private static final List<TreesOfBiomes> TREES_OF_WOODED_BIOMES = List.of(
            new TreesOfBiomes(BiomeTags.IS_JUNGLE, 12),
            new TreesOfBiomes(BiomeTags.IS_FOREST, 8),
            new TreesOfBiomes(BiomeTags.IS_TAIGA, 8));
    private static final int TREES_PER_CELL_ELSEWHERE = 0;

    private final ChunkGenerator generator;
    private final RandomState randomState;
    private final LevelHeightAccessor heightAccessor;
    private final Registry<Biome> biomeRegistry;
    private final NoiseBiomeResolver biomeResolver;

    public WorldGenerationLand(ChunkGenerator generator, RandomState randomState, LevelHeightAccessor heightAccessor,
            Registry<Biome> biomeRegistry) {
        this.generator = generator;
        this.randomState = randomState;
        this.heightAccessor = heightAccessor;
        this.biomeRegistry = biomeRegistry;
        this.biomeResolver = generator.getBiomeSource().createUncachedResolver(randomState);
    }

    public static WorldGenerationLand ofOverworld(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        ServerChunkCache chunkSource = overworld.getChunkSource();
        return new WorldGenerationLand(chunkSource.getGenerator(), chunkSource.randomState(), overworld,
                server.registryAccess().lookupOrThrow(Registries.BIOME));
    }

    @Override
    public LandCell untouchedCell(int cellX, int cellZ) {
        int centreBlockX = cellX * Engine.LAND_CELL_SIZE + Engine.LAND_CELL_SIZE / 2;
        int centreBlockZ = cellZ * Engine.LAND_CELL_SIZE + Engine.LAND_CELL_SIZE / 2;
        int groundHeight = generator.getFirstOccupiedHeight(centreBlockX, centreBlockZ, Heightmap.Types.OCEAN_FLOOR_WG,
                heightAccessor, randomState);
        Holder<Biome> biome = biomeResolver.getNoiseBiome(QuartPos.fromBlock(centreBlockX),
                QuartPos.fromBlock(groundHeight), QuartPos.fromBlock(centreBlockZ));
        return new LandCell(cellX, cellZ, biomeRegistry.getId(biome.value()), groundHeight, treesPerCellOf(biome));
    }

    private static int treesPerCellOf(Holder<Biome> biome) {
        for (TreesOfBiomes wooded : TREES_OF_WOODED_BIOMES) {
            if (biome.is(wooded.biomes())) {
                return wooded.treesPerCell();
            }
        }
        return TREES_PER_CELL_ELSEWHERE;
    }
}
