package io.github.mbarneto.civsim.materialize;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

public final class PlotClearing {
    private static final int DEEPEST_FILL_BELOW_CLEARED_GROUND = 10;

    private static final Set<Block> GROWING_SOLID_BLOCKS = Set.of(Blocks.CACTUS, Blocks.BAMBOO,
            Blocks.BROWN_MUSHROOM_BLOCK, Blocks.RED_MUSHROOM_BLOCK, Blocks.MUSHROOM_STEM, Blocks.PUMPKIN,
            Blocks.MELON, Blocks.BEE_NEST, Blocks.MANGROVE_ROOTS);

    private PlotClearing() {}

    static void clearPlot(ServerLevel level, PlotGround ground, int plotX, int plotZ) {
        int clearedGroundY = groundYAtLevelColumn(level, ground, plotX, plotZ);
        clearColumns(level, ground, plotX, plotZ, clearedGroundY, 0, ground.columnCount());
    }

    static int groundYAtLevelColumn(ServerLevel level, PlotGround ground, int plotX, int plotZ) {
        int levelColumnX = plotX + ground.levelColumnEast();
        int levelColumnZ = plotZ + ground.levelColumnSouth();
        for (int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, levelColumnX, levelColumnZ) - 1;
                y >= level.getMinY(); y--) {
            BlockState state = level.getBlockState(new BlockPos(levelColumnX, y, levelColumnZ));
            if (isGround(state) || state.is(Blocks.WATER)) {
                return y;
            }
        }
        throw new IllegalStateException("Found no ground under the centre of the Plot at (" + plotX + ", " + plotZ
                + ") to level it to");
    }

    static void clearColumns(ServerLevel level, PlotGround ground, int plotX, int plotZ, int clearedGroundY,
            int firstColumn, int endColumn) {
        for (int column = firstColumn; column < endColumn; column++) {
            clearColumn(level, plotX + ground.westEdge() + column % ground.width(),
                    plotZ + ground.northEdge() + column / ground.width(), clearedGroundY);
        }
    }

    private static void clearColumn(ServerLevel level, int x, int z, int clearedGroundY) {
        for (int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1; y > clearedGroundY; y--) {
            level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        int deepestFilledY = Math.max(level.getMinY(), clearedGroundY - DEEPEST_FILL_BELOW_CLEARED_GROUND + 1);
        for (int y = clearedGroundY; y >= deepestFilledY; y--) {
            BlockPos position = new BlockPos(x, y, z);
            if (isGround(level.getBlockState(position))) {
                return;
            }
            BlockState fill = y == clearedGroundY ? Blocks.GRASS_BLOCK.defaultBlockState()
                    : Blocks.DIRT.defaultBlockState();
            level.setBlock(position, fill, Block.UPDATE_ALL);
        }
    }

    private static boolean isGround(BlockState state) {
        return state.is(BlockTags.BLOCKS_MOTION_NO_LEAVES) && !state.is(BlockTags.LOGS)
                && !GROWING_SOLID_BLOCKS.contains(state.getBlock());
    }
}
