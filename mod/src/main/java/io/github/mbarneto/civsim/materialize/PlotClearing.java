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
    static final int WEST_EDGE = HouseShape.WEST_EDGE;
    static final int EAST_EDGE = HouseShape.EAST_EDGE;
    static final int NORTH_EDGE = 0;
    static final int SOUTH_EDGE = HouseShape.SOUTH_EDGE;
    static final int COLUMN_COUNT = (EAST_EDGE - WEST_EDGE + 1) * (SOUTH_EDGE - NORTH_EDGE + 1);
    private static final int CENTRE_EAST = 0;
    private static final int CENTRE_SOUTH = 3;
    private static final int DEEPEST_FILL_BELOW_CLEARED_GROUND = 10;

    private static final Set<Block> GROWING_SOLID_BLOCKS = Set.of(Blocks.CACTUS, Blocks.BAMBOO,
            Blocks.BROWN_MUSHROOM_BLOCK, Blocks.RED_MUSHROOM_BLOCK, Blocks.MUSHROOM_STEM, Blocks.PUMPKIN,
            Blocks.MELON, Blocks.BEE_NEST, Blocks.MANGROVE_ROOTS);

    private PlotClearing() {}

    public static void clearPlot(ServerLevel level, int plotX, int plotZ) {
        int clearedGroundY = groundYAtCentre(level, plotX, plotZ);
        clearColumns(level, plotX, plotZ, clearedGroundY, 0, COLUMN_COUNT);
    }

    static int groundYAtCentre(ServerLevel level, int plotX, int plotZ) {
        int centreX = plotX + CENTRE_EAST;
        int centreZ = plotZ + CENTRE_SOUTH;
        for (int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, centreX, centreZ) - 1; y >= level.getMinY(); y--) {
            BlockState state = level.getBlockState(new BlockPos(centreX, y, centreZ));
            if (isGround(state) || state.is(Blocks.WATER)) {
                return y;
            }
        }
        throw new IllegalStateException("Found no ground under the centre of the Plot at (" + plotX + ", " + plotZ
                + ") to level it to");
    }

    static void clearColumns(ServerLevel level, int plotX, int plotZ, int clearedGroundY, int firstColumn,
            int endColumn) {
        int width = EAST_EDGE - WEST_EDGE + 1;
        for (int column = firstColumn; column < endColumn; column++) {
            clearColumn(level, plotX + WEST_EDGE + column % width, plotZ + NORTH_EDGE + column / width,
                    clearedGroundY);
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
