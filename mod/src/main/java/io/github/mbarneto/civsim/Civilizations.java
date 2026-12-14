package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedDataType;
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

    private record PendingFounding(int orderNumber, int settlementX, int settlementZ, Ruler ruler) {
        boolean isAt(int x, int z) {
            return settlementX == x && settlementZ == z;
        }
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Codec<Ruler> RULER_CODEC = UUIDUtil.CODEC.optionalFieldOf("player_id").codec().xmap(
            playerId -> playerId.<Ruler>map(PlayerRuler::new).orElseGet(AiRuler::new),
            ruler -> switch (ruler) {
                case PlayerRuler playerRuler -> Optional.of(playerRuler.playerId());
                case AiRuler aiRuler -> Optional.empty();
            });
    private static final Codec<Civilization> CIVILIZATION_CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.INT.fieldOf("id").forGetter(Civilization::id),
            Codec.INT.fieldOf("settlement_x").forGetter(Civilization::settlementX),
            Codec.INT.fieldOf("settlement_z").forGetter(Civilization::settlementZ),
            RULER_CODEC.fieldOf("ruler").forGetter(Civilization::ruler))
            .apply(fields, Civilization::new));
    private static final SavedDataType<SavedRecords<Integer, Civilization>> SAVED_CIVILIZATIONS =
            SavedRecords.type("civilizations", CIVILIZATION_CODEC, Civilization::id);
    private static final Codec<PendingFounding> PENDING_FOUNDING_CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.INT.fieldOf("order_number").forGetter(PendingFounding::orderNumber),
            Codec.INT.fieldOf("settlement_x").forGetter(PendingFounding::settlementX),
            Codec.INT.fieldOf("settlement_z").forGetter(PendingFounding::settlementZ),
            RULER_CODEC.fieldOf("ruler").forGetter(PendingFounding::ruler))
            .apply(fields, PendingFounding::new));
    private static final SavedDataType<SavedRecords<Integer, PendingFounding>> SAVED_PENDING_FOUNDINGS =
            SavedRecords.type("pending_foundings", PENDING_FOUNDING_CODEC, PendingFounding::orderNumber);

    private final EngineExchange exchange;
    private final Queue<Consumer<CivilizationReport>> awaitedReports = new ArrayDeque<>();
    private SavedRecords<Integer, Civilization> restoredCivilizationsById;
    private SavedRecords<Integer, PendingFounding> restoredPendingFoundingsByOrderNumber;
    private ReportInProgress reportInProgress;

    public Civilizations(EngineExchange exchange) {
        this.exchange = exchange;
        exchange.receive(Engine.MESSAGE_CIVILIZATION, Engine.CIVILIZATION_MESSAGE_LAYOUT, this::startReport);
        exchange.receive(Engine.MESSAGE_GOODS_STOCK, Engine.GOODS_STOCK_MESSAGE_LAYOUT, this::addGoodsStock);
        exchange.receive(Engine.MESSAGE_CITIZEN, Engine.CITIZEN_MESSAGE_LAYOUT, this::addCitizen);
        exchange.receive(Engine.MESSAGE_PLOT, Engine.PLOT_MESSAGE_LAYOUT, this::addPlot);
    }

    public void found(int settlementX, int settlementZ, Ruler ruler, Consumer<Civilization> whenFounded) {
        int orderNumber = pendingFoundingsByOrderNumber().all().stream().mapToInt(PendingFounding::orderNumber)
                .max().orElse(-1) + 1;
        PendingFounding founding = new PendingFounding(orderNumber, settlementX, settlementZ, ruler);
        pendingFoundingsByOrderNumber().put(founding);
        orderFounding(founding, whenFounded);
    }

    public Optional<Civilization> byId(int civilizationId) {
        return civilizationsById().get(civilizationId);
    }

    public List<Civilization> all() {
        return civilizationsById().all().stream().sorted(Comparator.comparingInt(Civilization::id)).toList();
    }

    public boolean anyFoundedOrOrdered() {
        return !civilizationsById().all().isEmpty() || !pendingFoundingsByOrderNumber().all().isEmpty();
    }

    public void restore(MinecraftServer server, int civilizationCountLoadedByEngine) {
        SavedRecords<Integer, Civilization> saved = SavedRecords.ofOverworld(server, SAVED_CIVILIZATIONS);
        List<Integer> savedIds = saved.all().stream().map(Civilization::id).sorted().toList();
        if (!savedIds.equals(IntStream.range(0, savedIds.size()).boxed().toList())
                || savedIds.size() > civilizationCountLoadedByEngine) {
            throw new IllegalStateException("This world saved the Rulers of Civilizations " + savedIds
                    + ", but the CivSim engine loaded Civilizations "
                    + IntStream.range(0, civilizationCountLoadedByEngine).boxed().toList());
        }
        restoredCivilizationsById = saved;
        restoredPendingFoundingsByOrderNumber = SavedRecords.ofOverworld(server, SAVED_PENDING_FOUNDINGS);
        List<PendingFounding> foundingsOrderedBeforeRestart = new ArrayList<>(pendingFoundingsByOrderNumber().all()
                .stream().sorted(Comparator.comparingInt(PendingFounding::orderNumber)).toList());
        LOGGER.info("Restored {} Civilizations with this world: {}; {} foundings were still in flight when it was"
                + " saved", savedIds.size(), all(), foundingsOrderedBeforeRestart.size());
        int lastCivilizationIdLoadedByEngine = civilizationCountLoadedByEngine - 1;
        if (savedIds.size() == civilizationCountLoadedByEngine) {
            orderFoundingsAgain(foundingsOrderedBeforeRestart);
            return;
        }
        for (int unknownId = savedIds.size(); unknownId < civilizationCountLoadedByEngine; unknownId++) {
            requestReport(unknownId, report -> {
                adoptFoundedBeforeRestart(report, foundingsOrderedBeforeRestart);
                if (report.civilizationId() == lastCivilizationIdLoadedByEngine) {
                    orderFoundingsAgain(foundingsOrderedBeforeRestart);
                }
            });
        }
    }

    public void requestReport(Civilization civilization, Consumer<CivilizationReport> whenReported) {
        requestReport(civilization.id(), whenReported);
    }

    public void onServerStopped(ServerStoppedEvent event) {
        restoredCivilizationsById = null;
        restoredPendingFoundingsByOrderNumber = null;
        awaitedReports.clear();
        reportInProgress = null;
    }

    private void orderFounding(PendingFounding founding, Consumer<Civilization> whenFounded) {
        MemorySegment order = exchange.queue(Engine.MESSAGE_FOUND_CIVILIZATION,
                Engine.FOUND_CIVILIZATION_MESSAGE_LAYOUT);
        Engine.setInt(order, Engine.FOUND_CIVILIZATION_MESSAGE_LAYOUT, "x", founding.settlementX());
        Engine.setInt(order, Engine.FOUND_CIVILIZATION_MESSAGE_LAYOUT, "z", founding.settlementZ());
        Engine.setInt(order, Engine.FOUND_CIVILIZATION_MESSAGE_LAYOUT, "ruler", switch (founding.ruler()) {
            case PlayerRuler playerRuler -> Engine.RULER_PLAYER;
            case AiRuler aiRuler -> Engine.RULER_AI;
        });
        awaitedReports.add(report -> {
            if (!founding.isAt(report.settlementX(), report.settlementZ())
                    || civilizationsById().contains(report.civilizationId())) {
                throw new IllegalStateException("Expected the engine to report a new Civilization with its Settlement"
                        + " at (" + founding.settlementX() + ", " + founding.settlementZ() + "), but it reported"
                        + " Civilization " + report.civilizationId() + " at (" + report.settlementX() + ", "
                        + report.settlementZ() + ")");
            }
            Civilization civilization = saveFounded(report.civilizationId(), founding);
            LOGGER.info("Civilization {} founded with its Settlement at ({}, {}), led by {}", civilization.id(),
                    civilization.settlementX(), civilization.settlementZ(), civilization.ruler());
            whenFounded.accept(civilization);
        });
    }

    private void adoptFoundedBeforeRestart(CivilizationReport report, List<PendingFounding> foundingsOrderedBeforeRestart) {
        PendingFounding founding = foundingsOrderedBeforeRestart.stream()
                .filter(ordered -> ordered.isAt(report.settlementX(), report.settlementZ()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("The CivSim engine loaded Civilization "
                        + report.civilizationId() + " with its Settlement at (" + report.settlementX() + ", "
                        + report.settlementZ() + "), but this world saved neither its Ruler nor a founding ordered"
                        + " there"));
        foundingsOrderedBeforeRestart.remove(founding);
        Civilization civilization = saveFounded(report.civilizationId(), founding);
        LOGGER.info("Civilization {} with its Settlement at ({}, {}), led by {}, adopted: the engine founded it"
                        + " before this world was saved, but the world saved only its founding order",
                civilization.id(), civilization.settlementX(), civilization.settlementZ(), civilization.ruler());
    }

    private void orderFoundingsAgain(List<PendingFounding> foundingsNeverReachingTheEngine) {
        for (PendingFounding founding : foundingsNeverReachingTheEngine) {
            LOGGER.info("Founding at ({}, {}), led by {}, ordered again: it never reached the engine before this"
                    + " world was saved", founding.settlementX(), founding.settlementZ(), founding.ruler());
            orderFounding(founding, civilization -> {});
        }
    }

    private Civilization saveFounded(int civilizationId, PendingFounding founding) {
        Civilization civilization = new Civilization(civilizationId, founding.settlementX(), founding.settlementZ(),
                founding.ruler());
        civilizationsById().put(civilization);
        pendingFoundingsByOrderNumber().remove(founding.orderNumber());
        return civilization;
    }

    private void requestReport(int civilizationId, Consumer<CivilizationReport> whenReported) {
        MemorySegment request = exchange.queue(Engine.MESSAGE_CIVILIZATION_REQUEST,
                Engine.CIVILIZATION_REQUEST_MESSAGE_LAYOUT);
        Engine.setInt(request, Engine.CIVILIZATION_REQUEST_MESSAGE_LAYOUT, "civilization_id", civilizationId);
        awaitedReports.add(report -> {
            if (report.civilizationId() != civilizationId) {
                throw new IllegalStateException("Expected the engine to report Civilization " + civilizationId
                        + ", but it reported Civilization " + report.civilizationId());
            }
            whenReported.accept(report);
        });
    }

    private SavedRecords<Integer, Civilization> civilizationsById() {
        if (restoredCivilizationsById == null) {
            throw new IllegalStateException("No Civilizations are restored: no server is running");
        }
        return restoredCivilizationsById;
    }

    private SavedRecords<Integer, PendingFounding> pendingFoundingsByOrderNumber() {
        if (restoredPendingFoundingsByOrderNumber == null) {
            throw new IllegalStateException("No pending foundings are restored: no server is running");
        }
        return restoredPendingFoundingsByOrderNumber;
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
                        Engine.getInt(goodsStock, layout, "amount"),
                        Engine.getInt(goodsStock, layout, "held_by")));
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
                        Engine.getInt(citizen, layout, "carried_goods_id"),
                        Engine.getInt(citizen, layout, "carried_amount")));
        deliverReportOnceComplete();
    }

    private void addPlot(MinecraftServer server, MemorySegment plot) {
        StructLayout layout = Engine.PLOT_MESSAGE_LAYOUT;
        reportInProgressFor(Engine.getInt(plot, layout, "civilization_id")).plots()
                .add(new CivilizationReport.Plot(
                        Engine.getInt(plot, layout, "plot_id"),
                        Engine.getInt(plot, layout, "kind"),
                        Engine.getInt(plot, layout, "x"),
                        Engine.getInt(plot, layout, "z"),
                        Engine.getInt(plot, layout, "wood_delivered"),
                        Engine.getInt(plot, layout, "wood_required"),
                        Engine.getInt(plot, layout, "labour_done"),
                        Engine.getInt(plot, layout, "labour_required"),
                        Engine.getInt(plot, layout, "stall_reason"),
                        Engine.getInt(plot, layout, "clearing_labour_done"),
                        Engine.getInt(plot, layout, "clearing_labour_required"),
                        Engine.getInt(plot, layout, "stock_capacity"),
                        Engine.getInt(plot, layout, "sowing_labour_done"),
                        Engine.getInt(plot, layout, "sowing_labour_required"),
                        Engine.getInt(plot, layout, "growing_steps_done"),
                        Engine.getInt(plot, layout, "growing_steps_required"),
                        Engine.getInt(plot, layout, "grain_harvested"),
                        Engine.getInt(plot, layout, "grain_per_harvest")));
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
