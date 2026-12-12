package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

public final class Civilizations {
    private record ReportInProgress(int civilizationId, int settlementX, int settlementZ, int landTrees,
            boolean isWatched, int goodsStockCount, int citizenCount, int plotCount, List<CivilizationReport.GoodsStock> goodsStocks,
            List<CivilizationReport.Citizen> citizens, List<CivilizationReport.Plot> plots) {

        boolean isComplete() {
            return goodsStocks.size() == goodsStockCount && citizens.size() == citizenCount
                    && plots.size() == plotCount;
        }

        CivilizationReport finished() {
            return new CivilizationReport(civilizationId, settlementX, settlementZ, landTrees, isWatched,
                    List.copyOf(goodsStocks), List.copyOf(citizens), List.copyOf(plots));
        }
    }

    private static final Logger LOGGER = LogUtils.getLogger();

    private final EngineExchange exchange;
    private final Map<Integer, Civilization> civilizationsById = new HashMap<>();
    private final Queue<Consumer<CivilizationReport>> awaitedReports = new ArrayDeque<>();
    private ReportInProgress reportInProgress;

    public Civilizations(EngineExchange exchange) {
        this.exchange = exchange;
        exchange.receive(Engine.MESSAGE_CIVILIZATION, Engine.CIVILIZATION_MESSAGE_LAYOUT, this::startReport);
        exchange.receive(Engine.MESSAGE_GOODS_STOCK, Engine.GOODS_STOCK_MESSAGE_LAYOUT, this::addGoodsStock);
        exchange.receive(Engine.MESSAGE_CITIZEN, Engine.CITIZEN_MESSAGE_LAYOUT, this::addCitizen);
        exchange.receive(Engine.MESSAGE_PLOT, Engine.PLOT_MESSAGE_LAYOUT, this::addPlot);
    }

    public void found(int settlementX, int settlementZ, Ruler ruler, Consumer<Civilization> whenFounded) {
        MemorySegment order = exchange.queue(Engine.MESSAGE_FOUND_CIVILIZATION,
                Engine.FOUND_CIVILIZATION_MESSAGE_LAYOUT);
        Engine.setInt(order, Engine.FOUND_CIVILIZATION_MESSAGE_LAYOUT, "x", settlementX);
        Engine.setInt(order, Engine.FOUND_CIVILIZATION_MESSAGE_LAYOUT, "z", settlementZ);
        Engine.setInt(order, Engine.FOUND_CIVILIZATION_MESSAGE_LAYOUT, "ruler", switch (ruler) {
            case PlayerRuler playerRuler -> Engine.RULER_PLAYER;
            case AiRuler aiRuler -> Engine.RULER_AI;
        });
        awaitedReports.add(report -> {
            if (report.settlementX() != settlementX || report.settlementZ() != settlementZ
                    || civilizationsById.containsKey(report.civilizationId())) {
                throw new IllegalStateException("Expected the engine to report a new Civilization with its Settlement"
                        + " at (" + settlementX + ", " + settlementZ + "), but it reported Civilization "
                        + report.civilizationId() + " at (" + report.settlementX() + ", " + report.settlementZ()
                        + ")");
            }
            Civilization civilization = new Civilization(report.civilizationId(), settlementX, settlementZ, ruler);
            civilizationsById.put(civilization.id(), civilization);
            LOGGER.info("Civilization {} founded with its Settlement at ({}, {}), led by {}", civilization.id(),
                    settlementX, settlementZ, ruler);
            whenFounded.accept(civilization);
        });
    }

    public Optional<Civilization> byId(int civilizationId) {
        return Optional.ofNullable(civilizationsById.get(civilizationId));
    }

    public List<Civilization> all() {
        return civilizationsById.values().stream().sorted(Comparator.comparingInt(Civilization::id)).toList();
    }

    public void requestReport(Civilization civilization, Consumer<CivilizationReport> whenReported) {
        MemorySegment request = exchange.queue(Engine.MESSAGE_CIVILIZATION_REQUEST,
                Engine.CIVILIZATION_REQUEST_MESSAGE_LAYOUT);
        Engine.setInt(request, Engine.CIVILIZATION_REQUEST_MESSAGE_LAYOUT, "civilization_id", civilization.id());
        awaitedReports.add(report -> {
            if (report.civilizationId() != civilization.id()) {
                throw new IllegalStateException("Expected the engine to report Civilization " + civilization.id()
                        + ", but it reported Civilization " + report.civilizationId());
            }
            whenReported.accept(report);
        });
    }

    public void onServerStopped(ServerStoppedEvent event) {
        civilizationsById.clear();
        awaitedReports.clear();
        reportInProgress = null;
    }

    private void startReport(MinecraftServer server, MemorySegment civilization) {
        if (reportInProgress != null) {
            throw new IllegalStateException("CivSim engine started reporting a Civilization before it finished"
                    + " reporting Civilization " + reportInProgress.civilizationId());
        }
        StructLayout layout = Engine.CIVILIZATION_MESSAGE_LAYOUT;
        reportInProgress = new ReportInProgress(
                Engine.getInt(civilization, layout, "civilization_id"),
                Engine.getInt(civilization, layout, "settlement_x"),
                Engine.getInt(civilization, layout, "settlement_z"),
                Engine.getInt(civilization, layout, "land_trees"),
                Engine.getInt(civilization, layout, "is_watched") != 0,
                Engine.getInt(civilization, layout, "goods_stock_count"),
                Engine.getInt(civilization, layout, "citizen_count"),
                Engine.getInt(civilization, layout, "plot_count"),
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        deliverReportOnceComplete();
    }

    private void addGoodsStock(MinecraftServer server, MemorySegment goodsStock) {
        StructLayout layout = Engine.GOODS_STOCK_MESSAGE_LAYOUT;
        reportInProgressFor(Engine.getInt(goodsStock, layout, "civilization_id")).goodsStocks()
                .add(new CivilizationReport.GoodsStock(
                        Engine.getInt(goodsStock, layout, "goods_id"),
                        Engine.getInt(goodsStock, layout, "amount")));
        deliverReportOnceComplete();
    }

    private void addCitizen(MinecraftServer server, MemorySegment citizen) {
        StructLayout layout = Engine.CITIZEN_MESSAGE_LAYOUT;
        reportInProgressFor(Engine.getInt(citizen, layout, "civilization_id")).citizens()
                .add(new CivilizationReport.Citizen(
                        Engine.getInt(citizen, layout, "citizen_id"),
                        Engine.getDouble(citizen, layout, "x"),
                        Engine.getDouble(citizen, layout, "z"),
                        Engine.getInt(citizen, layout, "job"),
                        Engine.getInt(citizen, layout, "task"),
                        Engine.getInt(citizen, layout, "carried_wood")));
        deliverReportOnceComplete();
    }

    private void addPlot(MinecraftServer server, MemorySegment plot) {
        StructLayout layout = Engine.PLOT_MESSAGE_LAYOUT;
        reportInProgressFor(Engine.getInt(plot, layout, "civilization_id")).plots()
                .add(new CivilizationReport.Plot(
                        Engine.getInt(plot, layout, "plot_id"),
                        Engine.getInt(plot, layout, "x"),
                        Engine.getInt(plot, layout, "z"),
                        Engine.getInt(plot, layout, "wood_delivered"),
                        Engine.getInt(plot, layout, "wood_required"),
                        Engine.getInt(plot, layout, "labour_done"),
                        Engine.getInt(plot, layout, "labour_required"),
                        Engine.getInt(plot, layout, "stall_reason"),
                        Engine.getInt(plot, layout, "clearing_labour_done"),
                        Engine.getInt(plot, layout, "clearing_labour_required")));
        deliverReportOnceComplete();
    }

    private ReportInProgress reportInProgressFor(int civilizationId) {
        if (reportInProgress == null || reportInProgress.civilizationId() != civilizationId) {
            throw new IllegalStateException("CivSim engine sent part of a report of Civilization " + civilizationId
                    + " outside that Civilization's report");
        }
        return reportInProgress;
    }

    private void deliverReportOnceComplete() {
        if (!reportInProgress.isComplete()) {
            return;
        }
        CivilizationReport report = reportInProgress.finished();
        reportInProgress = null;
        Consumer<CivilizationReport> awaitingReport = awaitedReports.poll();
        if (awaitingReport == null) {
            throw new IllegalStateException("CivSim engine reported Civilization " + report.civilizationId()
                    + ", which no part of the mod asked for");
        }
        awaitingReport.accept(report);
    }
}
