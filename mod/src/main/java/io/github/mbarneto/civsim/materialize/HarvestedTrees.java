package io.github.mbarneto.civsim.materialize;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.mbarneto.civsim.Engine;
import io.github.mbarneto.civsim.EngineExchange;
import io.github.mbarneto.civsim.SavedRecords;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Queue;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.slf4j.Logger;

public final class HarvestedTrees {
    private record LandCellKey(int cellX, int cellZ) {}

    private record MaterializedHarvest(int cellX, int cellZ, int treesHarvested) {
        static final Codec<MaterializedHarvest> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.INT.fieldOf("cell_x").forGetter(MaterializedHarvest::cellX),
                Codec.INT.fieldOf("cell_z").forGetter(MaterializedHarvest::cellZ),
                Codec.INT.fieldOf("trees_harvested").forGetter(MaterializedHarvest::treesHarvested))
                .apply(fields, MaterializedHarvest::new));

        LandCellKey key() {
            return new LandCellKey(cellX, cellZ);
        }
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int TREE_REACH = 5;
    private static final SavedDataType<SavedRecords<LandCellKey, MaterializedHarvest>> MATERIALIZED_HARVESTS =
            SavedRecords.type("materialized_harvests", MaterializedHarvest.CODEC, MaterializedHarvest::key);

    private HarvestedTrees() {}

    public static void register(EngineExchange exchange) {
        exchange.receive(Engine.MESSAGE_HARVESTED_LAND_CELL, Engine.HARVESTED_LAND_CELL_MESSAGE_LAYOUT,
                HarvestedTrees::materializeHarvest);
    }

    private static void materializeHarvest(MinecraftServer server, MemorySegment harvestedCell) {
        StructLayout layout = Engine.HARVESTED_LAND_CELL_MESSAGE_LAYOUT;
        LandCellKey cell = new LandCellKey(Engine.getInt(harvestedCell, layout, "cell_x"),
                Engine.getInt(harvestedCell, layout, "cell_z"));
        int treesHarvested = Engine.getInt(harvestedCell, layout, "trees_harvested");
        SavedRecords<LandCellKey, MaterializedHarvest> materializedHarvests =
                SavedRecords.ofOverworld(server, MATERIALIZED_HARVESTS);
        int treesAlreadyMaterialized = materializedHarvests.get(cell).map(MaterializedHarvest::treesHarvested).orElse(0);
        int treesToRemove = treesHarvested - treesAlreadyMaterialized;
        if (treesToRemove == 0) {
            return;
        }
        if (treesToRemove < 0) {
            throw new IllegalStateException("CivSim engine reported " + treesHarvested + " trees harvested in Land cell ("
                    + cell.cellX() + ", " + cell.cellZ() + "), fewer than the "
                    + treesAlreadyMaterialized + " already Materialized there");
        }
        ServerLevel level = server.overworld();
        int westEdge = cell.cellX() * Engine.LAND_CELL_SIZE;
        int northEdge = cell.cellZ() * Engine.LAND_CELL_SIZE;
        int eastEdge = westEdge + Engine.LAND_CELL_SIZE - 1;
        int southEdge = northEdge + Engine.LAND_CELL_SIZE - 1;
        if (!level.hasChunksAt(westEdge - Engine.LAND_CELL_SIZE, northEdge - Engine.LAND_CELL_SIZE,
                eastEdge + Engine.LAND_CELL_SIZE, southEdge + Engine.LAND_CELL_SIZE)) {
            return;
        }

        int treesRemoved = 0;
        for (int z = northEdge; z <= southEdge && treesRemoved < treesToRemove; z++) {
            for (int x = westEdge; x <= eastEdge && treesRemoved < treesToRemove; x++) {
                if (removeTreeRootedAt(level, x, z)) {
                    treesRemoved++;
                }
            }
        }
        materializedHarvests.put(new MaterializedHarvest(cell.cellX(), cell.cellZ(), treesHarvested));
        LOGGER.info("Materialized the harvest of Land cell ({}, {}): removed {} of {} newly harvested trees, {}"
                + " harvested there in all", cell.cellX(), cell.cellZ(), treesRemoved, treesToRemove, treesHarvested);
    }

    private static boolean removeTreeRootedAt(ServerLevel level, int x, int z) {
        BlockPos lowestLog = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
        if (!isLog(level, lowestLog)) {
            return false;
        }
        while (isLog(level, lowestLog.below())) {
            lowestLog = lowestLog.below();
        }
        if (!level.getBlockState(lowestLog.below()).is(BlockTags.DIRT)) {
            return false;
        }

        Set<BlockPos> logs = logsConnectedTo(level, lowestLog);
        Set<BlockPos> leaves = leavesHeldUpBy(level, logs);
        for (BlockPos leaf : leaves) {
            level.setBlock(leaf, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        for (BlockPos log : logs) {
            level.setBlock(log, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        return true;
    }

    private static Set<BlockPos> logsConnectedTo(ServerLevel level, BlockPos lowestLog) {
        Set<BlockPos> logs = new LinkedHashSet<>();
        Queue<BlockPos> unvisited = new ArrayDeque<>();
        logs.add(lowestLog);
        unvisited.add(lowestLog);
        while (!unvisited.isEmpty()) {
            BlockPos log = unvisited.remove();
            for (BlockPos neighbour : BlockPos.betweenClosed(log.offset(-1, 0, -1), log.offset(1, 1, 1))) {
                boolean isWithinReach = Math.abs(neighbour.getX() - lowestLog.getX()) <= TREE_REACH
                        && Math.abs(neighbour.getZ() - lowestLog.getZ()) <= TREE_REACH;
                if (isWithinReach && isLog(level, neighbour) && logs.add(neighbour.immutable())) {
                    unvisited.add(neighbour.immutable());
                }
            }
        }
        return logs;
    }

    private static Set<BlockPos> leavesHeldUpBy(ServerLevel level, Set<BlockPos> logs) {
        Set<BlockPos> leaves = new LinkedHashSet<>();
        Queue<BlockPos> unvisited = new ArrayDeque<>();
        for (BlockPos log : logs) {
            addFartherLeavesAround(level, log, 0, leaves, unvisited);
        }
        while (!unvisited.isEmpty()) {
            BlockPos leaf = unvisited.remove();
            addFartherLeavesAround(level, leaf, level.getBlockState(leaf).getValue(LeavesBlock.DISTANCE), leaves,
                    unvisited);
        }
        return leaves;
    }

    private static void addFartherLeavesAround(ServerLevel level, BlockPos centre, int distanceOfCentre,
            Set<BlockPos> leaves, Queue<BlockPos> unvisited) {
        for (Direction direction : Direction.values()) {
            BlockPos neighbour = centre.relative(direction);
            BlockState state = level.getBlockState(neighbour);
            if (state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT)
                    && state.getValue(LeavesBlock.DISTANCE) > distanceOfCentre && leaves.add(neighbour)) {
                unvisited.add(neighbour);
            }
        }
    }

    private static boolean isLog(ServerLevel level, BlockPos position) {
        return level.getBlockState(position).is(BlockTags.LOGS);
    }
}
