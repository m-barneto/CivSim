package io.github.mbarneto.civsim.materialize;

import io.github.mbarneto.civsim.CivSim;
import io.github.mbarneto.civsim.Engine;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class FarmCropsGameTest {
    private static final Identifier WHEAT_FOLLOWS_THE_FARMS_GROWING = Identifier.fromNamespaceAndPath(CivSim.MOD_ID,
            "materialize_wheat_follows_the_farms_growing");

    private static final int FARM_REACH = 2;
    private static final int GROUND_ABOVE_TEST_ORIGIN = 4;
    private static final int CIVILIZATION_ID_NO_ENGINE_USES = Integer.MAX_VALUE;
    private static final int CLEARING_LABOUR_REQUIRED = 100;
    private static final int SOWING_LABOUR_REQUIRED = 60;
    private static final int GROWING_STEPS_REQUIRED = 1200;
    private static final int GRAIN_PER_HARVEST = 4;
    private static final int TICKS_BEFORE_TIMEOUT = 100;

    @SubscribeEvent
    public static void registerTestFunctions(RegisterEvent event) {
        event.register(Registries.TEST_FUNCTION, WHEAT_FOLLOWS_THE_FARMS_GROWING,
                () -> (Consumer<GameTestHelper>) FarmCropsGameTest::wheatFollowsTheFarmsGrowing);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> environment = event.registerEnvironment(
                Identifier.fromNamespaceAndPath(CivSim.MOD_ID, "materialize_farm"));
        event.registerTest(WHEAT_FOLLOWS_THE_FARMS_GROWING, new FunctionGameTestInstance(
                ResourceKey.create(Registries.TEST_FUNCTION, WHEAT_FOLLOWS_THE_FARMS_GROWING),
                new TestData<>(environment, Identifier.withDefaultNamespace("empty"), TICKS_BEFORE_TIMEOUT, 0,
                        true)));
    }

    private static void wheatFollowsTheFarmsGrowing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.assertTrue(level == level.getServer().overworld(),
                "The test runs outside the Overworld, where Plots are Materialized");
        BlockPos farm = helper.absolutePos(new BlockPos(FARM_REACH + 1, GROUND_ABOVE_TEST_ORIGIN, FARM_REACH + 1));
        buildFlatGround(level, farm);

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment plot = arena.allocate(Engine.PLOT_MESSAGE_LAYOUT);
            setFarm(plot, farm, SOWING_LABOUR_REQUIRED, GROWING_STEPS_REQUIRED / 2, 0);
            Plots.materializeProgress(level.getServer(), plot);
            requireFarm(helper, level, farm, "on arrival at a Farm sown and half grown while unwatched", 0, 3);

            setFarm(plot, farm, SOWING_LABOUR_REQUIRED, GROWING_STEPS_REQUIRED * 3 / 4, 0);
            Plots.materializeProgress(level.getServer(), plot);
            requireFarm(helper, level, farm, "once three quarters grown", 0, 5);

            setFarm(plot, farm, SOWING_LABOUR_REQUIRED, GROWING_STEPS_REQUIRED, GRAIN_PER_HARVEST / 2);
            Plots.materializeProgress(level.getServer(), plot);
            requireFarm(helper, level, farm, "once ripe and half harvested", 12, CropBlock.MAX_AGE);

            setFarm(plot, farm, 0, 0, 0);
            Plots.materializeProgress(level.getServer(), plot);
            requireFarm(helper, level, farm, "once harvested and not yet sown again", 25, 0);
        }
        helper.succeed();
    }

    private static void setFarm(MemorySegment plot, BlockPos farm, int sowingLabourDone, int growingStepsDone,
            int grainHarvested) {
        StructLayout layout = Engine.PLOT_MESSAGE_LAYOUT;
        Engine.setInt(plot, layout, "civilization_id", CIVILIZATION_ID_NO_ENGINE_USES);
        Engine.setInt(plot, layout, "plot_id", 0);
        Engine.setInt(plot, layout, "x", farm.getX());
        Engine.setInt(plot, layout, "z", farm.getZ());
        Engine.setInt(plot, layout, "kind", Engine.PLOT_KIND_FARM);
        Engine.setInt(plot, layout, "clearing_labour_done", CLEARING_LABOUR_REQUIRED);
        Engine.setInt(plot, layout, "clearing_labour_required", CLEARING_LABOUR_REQUIRED);
        Engine.setInt(plot, layout, "sowing_labour_done", sowingLabourDone);
        Engine.setInt(plot, layout, "sowing_labour_required", SOWING_LABOUR_REQUIRED);
        Engine.setInt(plot, layout, "growing_steps_done", growingStepsDone);
        Engine.setInt(plot, layout, "growing_steps_required", GROWING_STEPS_REQUIRED);
        Engine.setInt(plot, layout, "grain_harvested", grainHarvested);
        Engine.setInt(plot, layout, "grain_per_harvest", GRAIN_PER_HARVEST);
    }

    private static void requireFarm(GameTestHelper helper, ServerLevel level, BlockPos farm, String when,
            int columnsWithoutWheat, int wheatAge) {
        int column = 0;
        for (int south = -FARM_REACH; south <= FARM_REACH; south++) {
            for (int east = -FARM_REACH; east <= FARM_REACH; east++, column++) {
                BlockPos ground = farm.offset(east, 0, south);
                BlockState groundState = level.getBlockState(ground);
                BlockState above = level.getBlockState(ground.above());
                helper.assertTrue(groundState.is(Blocks.FARMLAND),
                        "Column " + column + " " + when + " has " + groundState.getBlock() + " instead of tilled ground");
                if (column < columnsWithoutWheat) {
                    helper.assertTrue(above.isAir(),
                            "Column " + column + " " + when + " has " + above.getBlock() + " instead of no crop");
                } else {
                    helper.assertTrue(above.is(Blocks.WHEAT) && above.getValue(CropBlock.AGE) == wheatAge,
                            "Column " + column + " " + when + " has " + above + " instead of wheat of age "
                                    + wheatAge);
                }
            }
        }
    }

    private static void buildFlatGround(ServerLevel level, BlockPos farm) {
        for (int east = -FARM_REACH - 1; east <= FARM_REACH + 1; east++) {
            for (int south = -FARM_REACH - 1; south <= FARM_REACH + 1; south++) {
                for (int up = -3; up <= 3; up++) {
                    BlockState block = up > 0 ? Blocks.AIR.defaultBlockState()
                            : up == 0 ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.DIRT.defaultBlockState();
                    level.setBlock(farm.offset(east, up, south), block, 3);
                }
            }
        }
    }
}
