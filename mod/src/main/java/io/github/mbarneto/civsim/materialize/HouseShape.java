package io.github.mbarneto.civsim.materialize;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

final class HouseShape {
    record HouseBlock(int east, int up, int south, BlockState state) {}

    static final int WEST_EDGE = -2;
    static final int EAST_EDGE = 2;
    static final int NORTH_EDGE = 1;
    static final int SOUTH_EDGE = 5;
    private static final int FLOOR = -1;
    private static final int WALL_HEIGHT = 3;

    static final List<HouseBlock> BLOCKS_IN_BUILDING_ORDER = blocksInBuildingOrder();

    private HouseShape() {}

    private static List<HouseBlock> blocksInBuildingOrder() {
        List<HouseBlock> blocks = new ArrayList<>();
        addLayer(blocks, FLOOR, Blocks.OAK_PLANKS.defaultBlockState());
        for (int up = 0; up < WALL_HEIGHT; up++) {
            for (int south = NORTH_EDGE; south <= SOUTH_EDGE; south++) {
                for (int east = WEST_EDGE; east <= EAST_EDGE; east++) {
                    blocks.add(new HouseBlock(east, up, south, wallOrRoomAt(east, up, south)));
                }
            }
        }
        addLayer(blocks, WALL_HEIGHT, Blocks.OAK_SLAB.defaultBlockState());
        return List.copyOf(blocks);
    }

    private static void addLayer(List<HouseBlock> blocks, int up, BlockState state) {
        for (int south = NORTH_EDGE; south <= SOUTH_EDGE; south++) {
            for (int east = WEST_EDGE; east <= EAST_EDGE; east++) {
                blocks.add(new HouseBlock(east, up, south, state));
            }
        }
    }

    private static BlockState wallOrRoomAt(int east, int up, int south) {
        boolean isOnWestOrEastWall = east == WEST_EDGE || east == EAST_EDGE;
        boolean isOnNorthOrSouthWall = south == NORTH_EDGE || south == SOUTH_EDGE;
        boolean isDoorway = east == 0 && south == NORTH_EDGE && up < 2;
        if (isDoorway || !isOnWestOrEastWall && !isOnNorthOrSouthWall) {
            return Blocks.AIR.defaultBlockState();
        }
        if (isOnWestOrEastWall && isOnNorthOrSouthWall) {
            return Blocks.OAK_LOG.defaultBlockState();
        }
        boolean isWindow = up == 1 && (east == 0 || south == (NORTH_EDGE + SOUTH_EDGE) / 2);
        return isWindow ? Blocks.GLASS.defaultBlockState() : Blocks.OAK_PLANKS.defaultBlockState();
    }
}
