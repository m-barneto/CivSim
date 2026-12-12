package io.github.mbarneto.civsim.startsite;

import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

public final class Surveyor implements Surroundings {
    private final ChunkGenerator generator;
    private final MultiNoiseBiomeSource biomeSource;
    private final List<Pair<Climate.ParameterPoint, Holder<Biome>>> biomeTable;
    private final RandomState randomState;
    private final Climate.Sampler climateSampler;
    private final LevelHeightAccessor heights;
    private final RegionGrid grid;
    private final Map<Long, BiomeReading> surfaceBiomes = new ConcurrentHashMap<>();

    public Surveyor(ChunkGenerator generator, Holder.Reference<MultiNoiseBiomeSourceParameterList> biomeTable,
            RandomState randomState, LevelHeightAccessor heights, RegionGrid grid) {
        if (!usesBiomeTable(generator, biomeTable)) {
            throw new IllegalArgumentException(
                    "The generator's biome source doesn't use " + biomeTable.key().identifier());
        }
        this.generator = generator;
        this.biomeSource = (MultiNoiseBiomeSource) generator.getBiomeSource();
        this.biomeTable = biomeTable.value().parameters().values();
        this.randomState = randomState;
        this.climateSampler = randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED);
        this.heights = heights;
        this.grid = grid;
    }

    public static boolean usesBiomeTable(ChunkGenerator generator,
            Holder.Reference<MultiNoiseBiomeSourceParameterList> biomeTable) {
        return generator.getBiomeSource() instanceof MultiNoiseBiomeSource source && source.stable(biomeTable.key());
    }

    public RegionGrid grid() {
        return grid;
    }

    public Sighting sight(int x, int z) {
        int groundHeight = groundHeight(x, z);
        BiomeReading surface = biomeAt(x, groundHeight, z);
        surfaceBiomes.put(BlockPos.asLong(x, 0, z), surface);
        return new Sighting(grid.regionAt(x, z), x, z, groundHeight, generator.getSeaLevel(), surface.biome(),
                surface.tie());
    }

    public Survey survey(int x, int z) {
        Sighting sighting = sight(x, z);
        List<Survey.Beneath> beneath = new ArrayList<>();
        boolean biomeTieBeneath = false;
        for (int y = sighting.groundHeight() - 16; y >= heights.getMinY(); y -= 16) {
            BiomeReading reading = biomeAt(x, y, z);
            biomeTieBeneath |= reading.tie();
            Holder<Biome> biome = reading.biome();
            if (!biome.equals(sighting.surfaceBiome())
                    && beneath.stream().noneMatch(found -> found.biome().equals(biome))) {
                beneath.add(new Survey.Beneath(biome, y));
            }
        }
        return new Survey(sighting, List.copyOf(beneath), biomeTieBeneath);
    }

    @Override
    public int groundHeight(int x, int z) {
        return generator.getFirstFreeHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heights, randomState);
    }

    @Override
    public BiomeReading surfaceBiomeAt(int x, int z) {
        long key = BlockPos.asLong(x, 0, z);
        BiomeReading reading = surfaceBiomes.get(key);
        if (reading == null) {
            reading = Surroundings.super.surfaceBiomeAt(x, z);
            surfaceBiomes.put(key, reading);
        }
        return reading;
    }

    @Override
    public BiomeReading biomeAt(int x, int y, int z) {
        Climate.TargetPoint climate = climateSampler.sample(
                QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
        return new BiomeReading(biomeSource.getNoiseBiome(climate), isBiomeTie(climate));
    }

    private boolean isBiomeTie(Climate.TargetPoint climate) {
        long leastDistance = Long.MAX_VALUE;
        Holder<Biome> nearest = null;
        boolean tie = false;
        for (Pair<Climate.ParameterPoint, Holder<Biome>> entry : biomeTable) {
            long distance = entry.getFirst().fitness(climate);
            if (distance < leastDistance) {
                leastDistance = distance;
                nearest = entry.getSecond();
                tie = false;
            } else if (distance == leastDistance && !entry.getSecond().equals(nearest)) {
                tie = true;
            }
        }
        return tie;
    }
}
