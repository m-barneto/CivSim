package io.github.mbarneto.civsim.status;

import com.mojang.logging.LogUtils;
import io.github.mbarneto.civsim.AiRuler;
import io.github.mbarneto.civsim.CivSim;
import io.github.mbarneto.civsim.Civilization;
import io.github.mbarneto.civsim.CivilizationReport;
import io.github.mbarneto.civsim.DebugCommands;
import io.github.mbarneto.civsim.PlayerRuler;
import io.github.mbarneto.civsim.Ruler;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

public final class CivilizationStatusBroadcast {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int TICKS_BETWEEN_BROADCASTS = 5;
    private static final int BROADCASTS_BETWEEN_LOGS = 40;

    private boolean awaitingReports;
    private int broadcastsSent;

    private CivilizationStatusBroadcast() {}

    public static void register() {
        CivilizationStatusBroadcast broadcast = new CivilizationStatusBroadcast();
        NeoForge.EVENT_BUS.addListener(broadcast::requestReportsNowAndThen);
        NeoForge.EVENT_BUS.addListener(broadcast::stopAwaitingReports);
    }

    private void requestReportsNowAndThen(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        List<Civilization> civilizations = CivSim.civilizations().all();
        if (awaitingReports || server.getTickCount() % TICKS_BETWEEN_BROADCASTS != 0
                || server.getPlayerCount() == 0 || civilizations.isEmpty()) {
            return;
        }
        List<CivilizationReport> reports = new ArrayList<>();
        awaitingReports = true;
        for (Civilization civilization : civilizations) {
            CivSim.civilizations().requestReport(civilization, report -> {
                reports.add(report);
                if (reports.size() == civilizations.size()) {
                    send(server, civilizations, reports);
                }
            });
        }
    }

    private void send(MinecraftServer server, List<Civilization> civilizations, List<CivilizationReport> reports) {
        awaitingReports = false;
        List<String> lines = new ArrayList<>();
        lines.add("CivSim  day " + CivSim.exchange().calendarDay() + "  speed "
                + BigDecimal.valueOf(CivSim.exchange().speed()).stripTrailingZeros().toPlainString() + "x");
        for (int index = 0; index < reports.size(); index++) {
            lines.addAll(describe(server, civilizations.get(index), reports.get(index)));
        }
        PacketDistributor.sendToAllPlayers(new CivilizationStatusPayload(lines));
        if (broadcastsSent++ % BROADCASTS_BETWEEN_LOGS == 0) {
            LOGGER.info("Civilization status sent to {} players: {}", server.getPlayerCount(), String.join(" | ", lines));
        }
    }

    private static List<String> describe(MinecraftServer server, Civilization civilization, CivilizationReport report) {
        List<String> lines = new ArrayList<>();
        lines.add("Civilization " + report.civilizationId() + "  " + rulerName(server, civilization.ruler())
                + "  Settlement (" + report.settlementX() + ", " + report.settlementZ() + ")  "
                + (report.isWatched() ? "Watched" : "not Watched"));
        Map<Integer, Map<Integer, Integer>> citizenCountsByJobAndTask = new TreeMap<>();
        for (CivilizationReport.Citizen citizen : report.citizens()) {
            citizenCountsByJobAndTask.computeIfAbsent(citizen.job(), job -> new TreeMap<>())
                    .merge(citizen.task(), 1, Integer::sum);
        }
        citizenCountsByJobAndTask.forEach((job, citizenCountsByTask) -> lines.add("  Job " + DebugCommands.jobName(job)
                + ": " + citizenCountsByTask.entrySet().stream()
                        .map(tasks -> tasks.getValue() + " " + DebugCommands.taskName(tasks.getKey()))
                        .collect(Collectors.joining(", "))));
        lines.add("  Goods: " + report.goodsStocks().stream()
                .map(stock -> CivSim.goodsCatalogue().nameOf(stock.goodsId()) + " " + stock.amount())
                .collect(Collectors.joining(", ")) + "   Land: " + report.landTrees() + " trees left");
        for (CivilizationReport.Plot plot : report.plots()) {
            lines.add("  Plot " + plot.plotId() + " (" + plot.x() + ", " + plot.z() + "): Cleared " + plot.clearingLabourDone() + "/"
                    + plot.clearingLabourRequired() + ", wood " + plot.woodDelivered()
                    + "/" + plot.woodRequired() + ", labour " + plot.labourDone() + "/" + plot.labourRequired() + ", "
                    + DebugCommands.stallName(plot.stallReason()));
        }
        return lines;
    }

    private static String rulerName(MinecraftServer server, Ruler ruler) {
        return switch (ruler) {
            case AiRuler aiRuler -> "AI Ruler";
            case PlayerRuler playerRuler -> {
                ServerPlayer player = server.getPlayerList().getPlayer(playerRuler.playerId());
                yield player == null ? "offline player Ruler" : player.getGameProfile().name() + " (player)";
            }
        };
    }

    private void stopAwaitingReports(ServerStoppedEvent event) {
        awaitingReports = false;
    }
}
