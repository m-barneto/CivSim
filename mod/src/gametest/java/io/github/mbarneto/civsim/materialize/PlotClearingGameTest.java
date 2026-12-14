package io.github.mbarneto.civsim.materialize;

import io.github.mbarneto.civsim.CivSim;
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
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class PlotClearingGameTest {
    private static final Identifier CLEARED_PLOT_IS_LEVEL_AND_BARE = Identifier.fromNamespaceAndPath(CivSim.MOD_ID,
            "materialize_cleared_plot_is_level_and_bare");

    private static final int WEST_EDGE = -2;
    private static final int EAST_EDGE = 2;
    private static final int NORTH_EDGE = 0;
    private static final int SOUTH_EDGE = 5;
    private static final int CENTRE_SOUTH = 3;
    private static final int SLOPE_BASE_ABOVE_TEST_ORIGIN = 4;
    private static final int CENTRE_GROUND_ABOVE_SLOPE_BASE = 2;
    private static final int DEPTH_BELOW_SLOPE_BASE = 4;
    private static final int HEIGHT_ABOVE_SLOPE_BASE = 14;
    private static final int TICKS_BEFORE_TIMEOUT = 100;

    @SubscribeEvent
    public static void registerTestFunctions(RegisterEvent event) {
        event.register(Registries.TEST_FUNCTION, CLEARED_PLOT_IS_LEVEL_AND_BARE,
                () -> (Consumer<GameTestHelper>) PlotClearingGameTest::clearedPlotIsLevelAndBare);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> environment = event.registerEnvironment(
                Identifier.fromNamespaceAndPath(CivSim.MOD_ID, "materialize"));
        event.registerTest(CLEARED_PLOT_IS_LEVEL_AND_BARE, new FunctionGameTestInstance(
                ResourceKey.create(Registries.TEST_FUNCTION, CLEARED_PLOT_IS_LEVEL_AND_BARE),
                new TestData<>(environment, Identifier.withDefaultNamespace("empty"), TICKS_BEFORE_TIMEOUT, 0,
                        true)));
    }

    private static void clearedPlotIsLevelAndBare(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos plot = helper.absolutePos(new BlockPos(-WEST_EDGE + 1, SLOPE_BASE_ABOVE_TEST_ORIGIN, 1));
        int slopeBaseY = plot.getY();
        int centreGroundY = slopeBaseY + CENTRE_GROUND_ABOVE_SLOPE_BASE;
        int outsideEast = plot.getX() + EAST_EDGE + 1;

        buildSlopedWoodedGround(level, plot);
        BlockPos flowerOutsideThePlot = new BlockPos(outsideEast, groundYOfEastOffset(slopeBaseY, EAST_EDGE + 1) + 1,
                plot.getZ() + CENTRE_SOUTH);
        level.setBlock(flowerOutsideThePlot, Blocks.POPPY.defaultBlockState(), 3);

        PlotClearing.clearPlot(level, PlotGround.of(CivSim.plotKinds().named(PlotGround.HOUSE_KIND_NAME)), plot.getX(),
                plot.getZ());

        for (int east = WEST_EDGE; east <= EAST_EDGE; east++) {
            for (int south = NORTH_EDGE; south <= SOUTH_EDGE; south++) {
                int x = plot.getX() + east;
                int z = plot.getZ() + south;
                String column = "column (" + x + ", " + z + ") at east " + east + ", south " + south;
                BlockState ground = level.getBlockState(new BlockPos(x, centreGroundY, z));
                helper.assertTrue(ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT),
                        "The " + column + " has " + ground.getBlock() + " instead of ground at the centre height "
                                + centreGroundY);
                for (int y = centreGroundY + 1; y <= slopeBaseY + HEIGHT_ABOVE_SLOPE_BASE; y++) {
                    BlockState above = level.getBlockState(new BlockPos(x, y, z));
                    helper.assertTrue(above.isAir(),
                            "The " + column + " still has " + above.getBlock() + " at y " + y + " above the ground");
                }
            }
        }

        helper.assertTrue(level.getBlockState(flowerOutsideThePlot).is(Blocks.POPPY),
                "The flower on the column just outside the Plot at " + flowerOutsideThePlot + " was Cleared");
        helper.assertTrue(level.getBlockState(flowerOutsideThePlot.below()).is(Blocks.GRASS_BLOCK),
                "The ground of the column just outside the Plot at " + flowerOutsideThePlot.below()
                        + " was changed");
        helper.succeed();
    }

    private static void buildSlopedWoodedGround(ServerLevel level, BlockPos plot) {
        int slopeBaseY = plot.getY();
        for (int east = WEST_EDGE - 1; east <= EAST_EDGE + 1; east++) {
            for (int south = NORTH_EDGE - 1; south <= SOUTH_EDGE + 1; south++) {
                int x = plot.getX() + east;
                int z = plot.getZ() + south;
                int groundY = groundYOfEastOffset(slopeBaseY, east);
                for (int y = slopeBaseY - DEPTH_BELOW_SLOPE_BASE; y <= slopeBaseY + HEIGHT_ABOVE_SLOPE_BASE; y++) {
                    BlockState block = y > groundY ? Blocks.AIR.defaultBlockState()
                            : y == groundY ? Blocks.GRASS_BLOCK.defaultBlockState()
                            : y >= groundY - 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
                    level.setBlock(new BlockPos(x, y, z), block, 3);
                }
            }
        }

        int centreGroundY = slopeBaseY + CENTRE_GROUND_ABOVE_SLOPE_BASE;
        int centreX = plot.getX();
        int centreZ = plot.getZ() + CENTRE_SOUTH;
        for (int trunk = 1; trunk <= 4; trunk++) {
            level.setBlock(new BlockPos(centreX, centreGroundY + trunk, centreZ), Blocks.OAK_LOG.defaultBlockState(),
                    3);
        }
        for (int leavesEast = -1; leavesEast <= 1; leavesEast++) {
            for (int leavesSouth = -1; leavesSouth <= 1; leavesSouth++) {
                for (int leavesUp = 4; leavesUp <= 6; leavesUp++) {
                    BlockPos leaves = new BlockPos(centreX + leavesEast, centreGroundY + leavesUp,
                            centreZ + leavesSouth);
                    if (level.getBlockState(leaves).isAir()) {
                        level.setBlock(leaves, Blocks.OAK_LEAVES.defaultBlockState(), 3);
                    }
                }
            }
        }

        int westGroundY = groundYOfEastOffset(slopeBaseY, WEST_EDGE);
        level.setBlock(new BlockPos(plot.getX() + WEST_EDGE, westGroundY + 1, plot.getZ() + NORTH_EDGE),
                Blocks.SHORT_GRASS.defaultBlockState(), 3);

        int eastGroundY = groundYOfEastOffset(slopeBaseY, EAST_EDGE);
        for (int trunk = 1; trunk <= 3; trunk++) {
            level.setBlock(new BlockPos(plot.getX() + EAST_EDGE, eastGroundY + trunk, plot.getZ() + SOUTH_EDGE),
                    Blocks.OAK_LOG.defaultBlockState(), 3);
        }
    }

    private static int groundYOfEastOffset(int slopeBaseY, int east) {
        return slopeBaseY + CENTRE_GROUND_ABOVE_SLOPE_BASE + east;
    }
}
