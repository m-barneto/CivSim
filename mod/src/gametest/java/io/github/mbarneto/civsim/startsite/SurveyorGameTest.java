package io.github.mbarneto.civsim.startsite;

import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.biome.NoiseBiomeChunk;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

public final class SurveyorGameTest {
    private static final StructureManager NO_STRUCTURES = new StructureManager(null, null, null) {
        @Override
        public List<StructureStart> startsForStructure(int sectionX, int sectionZ, Predicate<Structure> matcher) {
            return List.of();
        }
    };

    static void surveyMatchesGeneratedChunks(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        Overworld overworld = Overworld.of(helper);
        ChunkGenerator generator = overworld.generator();
        ChunkGenerator generatorWithoutCarvers = new NoiseBasedChunkGenerator(
                generator.getBiomeSource(), ((NoiseBasedChunkGenerator) generator).generatorSettings()) {
            @Override
            public BiomeGenerationSettings getBiomeGenerationSettings(Holder<Biome> biome) {
                return BiomeGenerationSettings.EMPTY;
            }
        };
        LevelHeightAccessor heights = overworld.heights();
        RandomState randomState = overworld.randomState();
        Climate.Sampler climateSampler = randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED);
        PalettedContainerFactory containerFactory = PalettedContainerFactory.create(registries);
        List<Pair<Climate.ParameterPoint, Holder<Biome>>> climates = overworld.biomeTable().value().parameters().values();
        Surveyor surveyor = overworld.surveyor(new RegionGrid(512, 32));

        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                ChunkPos pos = new ChunkPos(i * 125 - 250, j * 125 - 250);
                ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, heights, containerFactory, null);
                generator.createNoiseBiomes(randomState, Blender.empty(), chunk, containerFactory).join();
                NoiseBiomeChunk noiseBiomes = chunk.getNoiseBiomeChunk();
                generator.createBiomes(noiseBiomes, randomState, chunk).join();
                chunk.setPersistedStatus(ChunkStatus.BIOMES);
                generatorWithoutCarvers.buildTerrain(chunk, Blender.empty(), randomState, NO_STRUCTURES, null,
                        generator.getBiomeSource().possibleBiomes()).join();
                Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.OCEAN_FLOOR_WG));

                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        int x = pos.getBlockX(lx);
                        int z = pos.getBlockZ(lz);
                        String at = "Survey at " + x + ", " + z;
                        Survey survey = surveyor.survey(x, z);
                        int ground = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, lx, lz) + 1;
                        helper.assertValueEqual(survey.sighting().groundHeight(), ground, at + " ground height");
                        helper.assertTrue(
                                biomesTheChunkCouldHave(noiseBiomes, climateSampler, climates, x, ground, z).contains(survey.sighting().surfaceBiome()),
                                at + " surface biome " + survey.sighting().surfaceBiome().getRegisteredName());

                        Set<Holder<Biome>> seen = new HashSet<>(Set.of(survey.sighting().surfaceBiome()));
                        List<Survey.Beneath> rebuilt = new ArrayList<>();
                        for (int y = ground - 16; y >= heights.getMinY(); y -= 16) {
                            Set<Holder<Biome>> allowed = biomesTheChunkCouldHave(noiseBiomes, climateSampler, climates, x, y, z);
                            int readY = y;
                            Optional<Survey.Beneath> claimed = survey.beneath().stream().filter(b -> b.highestY() == readY).findFirst();
                            if (claimed.isPresent() && allowed.contains(claimed.get().biome()) && seen.add(claimed.get().biome())) {
                                rebuilt.add(claimed.get());
                            } else if (Collections.disjoint(allowed, seen)) {
                                helper.fail(at + " misses the biome at Y " + y);
                            }
                        }
                        helper.assertValueEqual(survey.beneath(), rebuilt, at + " biomes beneath");
                    }
                }
            }
        }
        helper.succeed();
    }

    record Overworld(ChunkGenerator generator, Holder.Reference<MultiNoiseBiomeSourceParameterList> biomeTable, RandomState randomState, LevelHeightAccessor heights) {
        static Overworld of(GameTestHelper helper) {
            return of(helper, helper.getLevel().getSeed());
        }

        static Overworld of(GameTestHelper helper, long seed) {
            RegistryAccess registries = helper.getLevel().registryAccess();
            LevelStem overworld = registries.lookupOrThrow(Registries.WORLD_PRESET)
                    .getOrThrow(WorldPresets.NORMAL)
                    .value()
                    .overworld()
                    .orElseThrow();
            ChunkGenerator generator = overworld.generator();
            DimensionType type = overworld.type().value();
            LevelHeightAccessor heights = LevelHeightAccessor.create(type.minY(), type.height());
            RandomState randomState = RandomState.createForGenerator(registries.lookupOrThrow(Registries.NOISE), seed, generator, heights);
            Holder.Reference<MultiNoiseBiomeSourceParameterList> biomeTable = registries
                    .lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                    .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
            return new Overworld(generator, biomeTable, randomState, heights);
        }

        Surveyor surveyor(RegionGrid grid) {
            return new Surveyor(generator, biomeTable, randomState, heights, grid);
        }
    }

    private static Set<Holder<Biome>> biomesTheChunkCouldHave(
            NoiseBiomeChunk noiseBiomes, Climate.Sampler climateSampler, List<Pair<Climate.ParameterPoint, Holder<Biome>>> climates, int x, int y, int z) {
        int qx = QuartPos.fromBlock(x);
        int qy = QuartPos.fromBlock(y);
        int qz = QuartPos.fromBlock(z);
        Holder<Biome> generated = noiseBiomes.getNoiseBiome(qx, qy, qz);
        Climate.TargetPoint target = climateSampler.sample(qx, qy, qz);
        long nearest = climates.stream()
                .filter(c -> c.getSecond().equals(generated))
                .mapToLong(c -> c.getFirst().fitness(target))
                .min()
                .orElseThrow();
        Set<Holder<Biome>> biomes = new HashSet<>();
        for (Pair<Climate.ParameterPoint, Holder<Biome>> c : climates) {
            if (c.getFirst().fitness(target) == nearest) {
                biomes.add(c.getSecond());
            }
        }
        return biomes;
    }
}
