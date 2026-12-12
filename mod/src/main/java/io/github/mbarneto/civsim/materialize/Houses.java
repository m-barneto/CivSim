package io.github.mbarneto.civsim.materialize;

import com.mojang.logging.LogUtils;
import io.github.mbarneto.civsim.Engine;
import io.github.mbarneto.civsim.EngineExchange;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

public final class Houses {
    private record PlotKey(int civilizationId, int plotId) {}

    private record MaterializedHouse(BlockPos doorstep, int placedBlockCount) {}

    private static final Logger LOGGER = LogUtils.getLogger();

    private final Map<PlotKey, MaterializedHouse> materializedHousesByPlot = new HashMap<>();

    private Houses() {}

    public static void register(EngineExchange exchange) {
        Houses houses = new Houses();
        exchange.receive(Engine.MESSAGE_WATCHED_PLOT, Engine.PLOT_MESSAGE_LAYOUT, houses::materializeProgress);
        NeoForge.EVENT_BUS.addListener(houses::forgetMaterializedHouses);
    }

    private void materializeProgress(MinecraftServer server, MemorySegment plot) {
        StructLayout layout = Engine.PLOT_MESSAGE_LAYOUT;
        PlotKey key = new PlotKey(Engine.getInt(plot, layout, "civilization_id"),
                Engine.getInt(plot, layout, "plot_id"));
        int plotX = Engine.getInt(plot, layout, "x");
        int plotZ = Engine.getInt(plot, layout, "z");
        List<HouseShape.HouseBlock> blocks = HouseShape.BLOCKS_IN_BUILDING_ORDER;
        int builtBlockCount = (int) ((long) blocks.size() * Engine.getInt(plot, layout, "labour_done")
                / Engine.getInt(plot, layout, "labour_required"));

        MaterializedHouse house = materializedHousesByPlot.get(key);
        int placedBlockCount = house == null ? 0 : house.placedBlockCount();
        if (builtBlockCount == placedBlockCount) {
            return;
        }
        ServerLevel level = server.overworld();
        if (!level.hasChunksAt(plotX + HouseShape.WEST_EDGE - 1, plotZ - 1, plotX + HouseShape.EAST_EDGE + 1,
                plotZ + HouseShape.SOUTH_EDGE + 1)) {
            return;
        }
        BlockPos doorstep = house != null ? house.doorstep() : new BlockPos(plotX,
                level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, plotX, plotZ), plotZ);
        for (HouseShape.HouseBlock block : blocks.subList(placedBlockCount, builtBlockCount)) {
            level.setBlock(doorstep.offset(block.east(), block.up(), block.south()), block.state(), Block.UPDATE_ALL);
        }
        materializedHousesByPlot.put(key, new MaterializedHouse(doorstep, builtBlockCount));
        if (placedBlockCount == 0 || builtBlockCount == blocks.size()) {
            LOGGER.info("Materialized {} of {} blocks of the house on Plot {} of Civilization {}, its doorstep at {}",
                    builtBlockCount, blocks.size(), key.plotId(), key.civilizationId(), doorstep.toShortString());
        }
    }

    private void forgetMaterializedHouses(ServerStoppedEvent event) {
        materializedHousesByPlot.clear();
    }
}
