package io.github.mbarneto.civsim.land;

import io.github.mbarneto.civsim.CivSim;
import io.github.mbarneto.civsim.Engine;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class LandGameTests {
    private static final Identifier TREES_FOLLOW_THE_BIOME = Identifier.fromNamespaceAndPath(CivSim.MOD_ID,
            "land_trees_follow_the_biome");
    private static final Identifier CHUNKS_STAY_UNGENERATED = Identifier.fromNamespaceAndPath(CivSim.MOD_ID,
            "land_chunks_stay_ungenerated");

    private static final long FIXED_SEED = 5;
    private static final int FOREST_CELL_X = 1;
    private static final int FOREST_CELL_Z = -1;
    private static final int OCEAN_CELL_X = -7;
    private static final int OCEAN_CELL_Z = 8;

    private static final int CELLS_AWAY_FROM_THE_TEST = 4096;
    private static final int ASKED_CELLS_ACROSS = 9;
    private static final int TICKS_A_STARTED_CHUNK_LOAD_WOULD_SHOW_WITHIN = 20;

    @SubscribeEvent
    public static void registerTestFunctions(RegisterEvent event) {
        event.register(Registries.TEST_FUNCTION, TREES_FOLLOW_THE_BIOME,
                () -> (Consumer<GameTestHelper>) LandGameTests::treesFollowTheBiome);
        event.register(Registries.TEST_FUNCTION, CHUNKS_STAY_UNGENERATED,
                () -> (Consumer<GameTestHelper>) LandGameTests::chunksStayUngenerated);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> environment = event.registerEnvironment(
                Identifier.fromNamespaceAndPath(CivSim.MOD_ID, "land"));
        for (Identifier test : new Identifier[] {TREES_FOLLOW_THE_BIOME, CHUNKS_STAY_UNGENERATED}) {
            event.registerTest(test, new FunctionGameTestInstance(
                    ResourceKey.create(Registries.TEST_FUNCTION, test),
                    new TestData<>(environment, Identifier.withDefaultNamespace("empty"), 100, 0, true)));
        }
    }

    private static void treesFollowTheBiome(GameTestHelper helper) {
        Registry<Biome> biomeRegistry = helper.getLevel().registryAccess().lookupOrThrow(Registries.BIOME);
        Land land = vanillaOverworldLandOfFixedSeed(helper.getLevel());

        LandCell forestCell = land.untouchedCell(FOREST_CELL_X, FOREST_CELL_Z);
        LandCell oceanCell = land.untouchedCell(OCEAN_CELL_X, OCEAN_CELL_Z);

        helper.assertValueEqual(forestCell.biome(), biomeRegistry.getId(biomeRegistry.getValueOrThrow(Biomes.FOREST)),
                "biome of the forest cell");
        helper.assertTrue(forestCell.trees() > 0, "The forest cell reports no trees: " + forestCell);
        helper.assertValueEqual(oceanCell.biome(), biomeRegistry.getId(biomeRegistry.getValueOrThrow(Biomes.OCEAN)),
                "biome of the ocean cell");
        helper.assertValueEqual(oceanCell.trees(), 0, "trees of the ocean cell");

        Land sameSeedAskedAgain = vanillaOverworldLandOfFixedSeed(helper.getLevel());
        helper.assertValueEqual(sameSeedAskedAgain.untouchedCell(FOREST_CELL_X, FOREST_CELL_Z), forestCell,
                "forest cell asked again for the same seed");
        helper.assertValueEqual(sameSeedAskedAgain.untouchedCell(OCEAN_CELL_X, OCEAN_CELL_Z), oceanCell,
                "ocean cell asked again for the same seed");
        helper.succeed();
    }

    private static void chunksStayUngenerated(GameTestHelper helper) {
        ServerLevel overworld = helper.getLevel().getServer().overworld();
        ServerChunkCache chunkSource = overworld.getChunkSource();
        BlockPos testOrigin = helper.absolutePos(BlockPos.ZERO);
        int firstCellX = Math.floorDiv(testOrigin.getX(), Engine.LAND_CELL_SIZE) + CELLS_AWAY_FROM_THE_TEST;
        int firstCellZ = Math.floorDiv(testOrigin.getZ(), Engine.LAND_CELL_SIZE) + CELLS_AWAY_FROM_THE_TEST;
        Runnable assertNoChunkOfTheAskedCellsExists = () -> {
            for (int cellZ = firstCellZ; cellZ < firstCellZ + ASKED_CELLS_ACROSS; cellZ++) {
                for (int cellX = firstCellX; cellX < firstCellX + ASKED_CELLS_ACROSS; cellX++) {
                    int chunkX = SectionPos.blockToSectionCoord(cellX * Engine.LAND_CELL_SIZE);
                    int chunkZ = SectionPos.blockToSectionCoord(cellZ * Engine.LAND_CELL_SIZE);
                    helper.assertTrue(chunkSource.getChunk(chunkX, chunkZ, ChunkStatus.EMPTY, false) == null,
                            "Chunk (" + chunkX + ", " + chunkZ + ") of an asked Land cell is loaded or generating");
                }
            }
        };

        assertNoChunkOfTheAskedCellsExists.run();
        int loadedChunksBeforeAsking = chunkSource.getLoadedChunksCount();

        Land land = WorldGenerationLand.ofOverworld(overworld.getServer());
        for (int cellZ = firstCellZ; cellZ < firstCellZ + ASKED_CELLS_ACROSS; cellZ++) {
            for (int cellX = firstCellX; cellX < firstCellX + ASKED_CELLS_ACROSS; cellX++) {
                land.untouchedCell(cellX, cellZ);
            }
        }

        helper.assertValueEqual(chunkSource.getLoadedChunksCount(), loadedChunksBeforeAsking,
                "loaded chunks after asking about the Land");
        helper.onEachTick(assertNoChunkOfTheAskedCellsExists);
        helper.runAfterDelay(TICKS_A_STARTED_CHUNK_LOAD_WOULD_SHOW_WITHIN, helper::succeed);
    }

    private static Land vanillaOverworldLandOfFixedSeed(ServerLevel testLevel) {
        RegistryAccess registries = testLevel.registryAccess();
        ChunkGenerator vanillaOverworldGenerator = registries.lookupOrThrow(Registries.WORLD_PRESET)
                .getOrThrow(WorldPresets.NORMAL).value().overworld().orElseThrow().generator();
        RandomState randomState = RandomState.createForGenerator(registries.lookupOrThrow(Registries.NOISE),
                FIXED_SEED, vanillaOverworldGenerator, testLevel);
        return new WorldGenerationLand(vanillaOverworldGenerator, randomState, testLevel,
                registries.lookupOrThrow(Registries.BIOME));
    }
}
