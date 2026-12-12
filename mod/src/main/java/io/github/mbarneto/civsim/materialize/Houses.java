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
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

public final class Houses {
    private record PlotKey(int civilizationId, int plotId) {}

    private record MaterializedPlot(int clearedGroundY, int clearedColumnCount, int placedBlockCount) {}

    private static final Logger LOGGER = LogUtils.getLogger();

    private final Map<PlotKey, MaterializedPlot> materializedPlotsByKey = new HashMap<>();

    private Houses() {}

    public static void register(EngineExchange exchange) {
        Houses houses = new Houses();
        exchange.receive(Engine.MESSAGE_WATCHED_PLOT, Engine.PLOT_MESSAGE_LAYOUT, houses::materializeProgress);
        NeoForge.EVENT_BUS.addListener(houses::forgetMaterializedPlots);
    }

    private void materializeProgress(MinecraftServer server, MemorySegment plot) {
        StructLayout layout = Engine.PLOT_MESSAGE_LAYOUT;
        PlotKey key = new PlotKey(Engine.getInt(plot, layout, "civilization_id"),
                Engine.getInt(plot, layout, "plot_id"));
        int plotKind = Engine.getInt(plot, layout, "kind");
        if (plotKind != Engine.PLOT_KIND_HOUSE) {
            throw new IllegalStateException("CivSim engine reported Plot " + key.plotId() + " of Civilization "
                    + key.civilizationId() + " of unknown kind " + plotKind);
        }
        int plotX = Engine.getInt(plot, layout, "x");
        int plotZ = Engine.getInt(plot, layout, "z");
        int clearedColumnCount = (int) ((long) PlotClearing.COLUMN_COUNT
                * Engine.getInt(plot, layout, "clearing_labour_done")
                / Engine.getInt(plot, layout, "clearing_labour_required"));
        List<HouseShape.HouseBlock> blocks = HouseShape.BLOCKS_IN_BUILDING_ORDER;
        int builtBlockCount = (int) ((long) blocks.size() * Engine.getInt(plot, layout, "labour_done")
                / Engine.getInt(plot, layout, "labour_required"));
        if (builtBlockCount > 0 && clearedColumnCount < PlotClearing.COLUMN_COUNT) {
            throw new IllegalStateException("CivSim engine reported building on Plot " + key.plotId()
                    + " of Civilization " + key.civilizationId() + " before it was Cleared");
        }

        MaterializedPlot materialized = materializedPlotsByKey.get(key);
        int alreadyClearedColumnCount = materialized == null ? 0 : materialized.clearedColumnCount();
        int placedBlockCount = materialized == null ? 0 : materialized.placedBlockCount();
        if (clearedColumnCount == alreadyClearedColumnCount && builtBlockCount == placedBlockCount) {
            return;
        }
        ServerLevel level = server.overworld();
        if (!level.hasChunksAt(plotX + PlotClearing.WEST_EDGE - 1, plotZ + PlotClearing.NORTH_EDGE - 1,
                plotX + PlotClearing.EAST_EDGE + 1, plotZ + PlotClearing.SOUTH_EDGE + 1)) {
            return;
        }
        int clearedGroundY = materialized != null ? materialized.clearedGroundY()
                : PlotClearing.groundYAtCentre(level, plotX, plotZ);

        PlotClearing.clearColumns(level, plotX, plotZ, clearedGroundY, alreadyClearedColumnCount,
                clearedColumnCount);
        BlockPos doorstep = new BlockPos(plotX, clearedGroundY + 1, plotZ);
        for (HouseShape.HouseBlock block : blocks.subList(placedBlockCount, builtBlockCount)) {
            level.setBlock(doorstep.offset(block.east(), block.up(), block.south()), block.state(), Block.UPDATE_ALL);
        }
        materializedPlotsByKey.put(key, new MaterializedPlot(clearedGroundY, clearedColumnCount, builtBlockCount));

        if (clearedColumnCount != alreadyClearedColumnCount
                && (alreadyClearedColumnCount == 0 || clearedColumnCount == PlotClearing.COLUMN_COUNT)) {
            LOGGER.info("Materialized Clearing of {} of {} columns of Plot {} of Civilization {}, levelled to Y {}",
                    clearedColumnCount, PlotClearing.COLUMN_COUNT, key.plotId(), key.civilizationId(),
                    clearedGroundY);
        }
        if (builtBlockCount != placedBlockCount && (placedBlockCount == 0 || builtBlockCount == blocks.size())) {
            LOGGER.info("Materialized {} of {} blocks of the house on Plot {} of Civilization {}, its doorstep at {}",
                    builtBlockCount, blocks.size(), key.plotId(), key.civilizationId(), doorstep.toShortString());
        }
    }

    private void forgetMaterializedPlots(ServerStoppedEvent event) {
        materializedPlotsByKey.clear();
    }
}
