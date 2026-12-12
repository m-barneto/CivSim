package io.github.mbarneto.civsim.materialize;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.mbarneto.civsim.Engine;
import io.github.mbarneto.civsim.EngineExchange;
import io.github.mbarneto.civsim.SavedRecords;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.slf4j.Logger;

public final class Houses {
    private record PlotKey(int civilizationId, int plotId) {}

    private record MaterializedPlot(int civilizationId, int plotId, int clearedGroundY, int clearedColumnCount,
            int placedBlockCount) {
        static final Codec<MaterializedPlot> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.INT.fieldOf("civilization_id").forGetter(MaterializedPlot::civilizationId),
                Codec.INT.fieldOf("plot_id").forGetter(MaterializedPlot::plotId),
                Codec.INT.fieldOf("cleared_ground_y").forGetter(MaterializedPlot::clearedGroundY),
                Codec.INT.fieldOf("cleared_column_count").forGetter(MaterializedPlot::clearedColumnCount),
                Codec.INT.fieldOf("placed_block_count").forGetter(MaterializedPlot::placedBlockCount))
                .apply(fields, MaterializedPlot::new));

        PlotKey key() {
            return new PlotKey(civilizationId, plotId);
        }
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final SavedDataType<SavedRecords<PlotKey, MaterializedPlot>> MATERIALIZED_PLOTS =
            SavedRecords.type("materialized_plots", MaterializedPlot.CODEC, MaterializedPlot::key);

    private Houses() {}

    public static void register(EngineExchange exchange) {
        exchange.receive(Engine.MESSAGE_WATCHED_PLOT, Engine.PLOT_MESSAGE_LAYOUT, Houses::materializeProgress);
    }

    private static void materializeProgress(MinecraftServer server, MemorySegment plot) {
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

        SavedRecords<PlotKey, MaterializedPlot> materializedPlots = SavedRecords.ofOverworld(server, MATERIALIZED_PLOTS);
        Optional<MaterializedPlot> materialized = materializedPlots.get(key);
        int alreadyClearedColumnCount = materialized.map(MaterializedPlot::clearedColumnCount).orElse(0);
        int placedBlockCount = materialized.map(MaterializedPlot::placedBlockCount).orElse(0);
        if (clearedColumnCount == alreadyClearedColumnCount && builtBlockCount == placedBlockCount) {
            return;
        }
        ServerLevel level = server.overworld();
        if (!level.hasChunksAt(plotX + PlotClearing.WEST_EDGE - 1, plotZ + PlotClearing.NORTH_EDGE - 1,
                plotX + PlotClearing.EAST_EDGE + 1, plotZ + PlotClearing.SOUTH_EDGE + 1)) {
            return;
        }
        int clearedGroundY = materialized.map(MaterializedPlot::clearedGroundY)
                .orElseGet(() -> PlotClearing.groundYAtCentre(level, plotX, plotZ));

        PlotClearing.clearColumns(level, plotX, plotZ, clearedGroundY, alreadyClearedColumnCount,
                clearedColumnCount);
        BlockPos doorstep = new BlockPos(plotX, clearedGroundY + 1, plotZ);
        for (HouseShape.HouseBlock block : blocks.subList(placedBlockCount, builtBlockCount)) {
            level.setBlock(doorstep.offset(block.east(), block.up(), block.south()), block.state(), Block.UPDATE_ALL);
        }
        materializedPlots.put(new MaterializedPlot(key.civilizationId(), key.plotId(), clearedGroundY,
                clearedColumnCount, builtBlockCount));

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
}
