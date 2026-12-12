package io.github.mbarneto.civsim.land;

import io.github.mbarneto.civsim.Engine;
import io.github.mbarneto.civsim.EngineExchange;
import java.lang.foreign.MemorySegment;
import java.util.ArrayDeque;
import java.util.Queue;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class LandRequests {
    private record RequestedCell(int cellX, int cellZ) {}

    private static final int CELLS_ANSWERED_PER_TICK = 81;

    private final EngineExchange exchange;
    private final Queue<RequestedCell> unansweredCells = new ArrayDeque<>();

    private LandRequests(EngineExchange exchange) {
        this.exchange = exchange;
    }

    public static void register(EngineExchange exchange) {
        LandRequests landRequests = new LandRequests(exchange);
        exchange.receive(Engine.MESSAGE_LAND_REQUEST, Engine.LAND_REQUEST_MESSAGE_LAYOUT,
                landRequests::rememberRequestedCells);
        NeoForge.EVENT_BUS.addListener(landRequests::answerNextCells);
        NeoForge.EVENT_BUS.addListener(landRequests::forgetUnansweredCells);
    }

    private void rememberRequestedCells(MinecraftServer server, MemorySegment landRequest) {
        int firstCellX = Engine.getInt(landRequest, Engine.LAND_REQUEST_MESSAGE_LAYOUT, "cell_x");
        int firstCellZ = Engine.getInt(landRequest, Engine.LAND_REQUEST_MESSAGE_LAYOUT, "cell_z");
        int cellsWide = Engine.getInt(landRequest, Engine.LAND_REQUEST_MESSAGE_LAYOUT, "cells_wide");
        int cellsDeep = Engine.getInt(landRequest, Engine.LAND_REQUEST_MESSAGE_LAYOUT, "cells_deep");
        for (int cellZ = firstCellZ; cellZ < firstCellZ + cellsDeep; cellZ++) {
            for (int cellX = firstCellX; cellX < firstCellX + cellsWide; cellX++) {
                unansweredCells.add(new RequestedCell(cellX, cellZ));
            }
        }
    }

    private void answerNextCells(ServerTickEvent.Pre event) {
        if (unansweredCells.isEmpty()) {
            return;
        }
        Land land = WorldGenerationLand.ofOverworld(event.getServer());
        for (int answered = 0; answered < CELLS_ANSWERED_PER_TICK && !unansweredCells.isEmpty(); answered++) {
            RequestedCell requested = unansweredCells.remove();
            LandCell cell = land.untouchedCell(requested.cellX(), requested.cellZ());
            MemorySegment answer = exchange.queue(Engine.MESSAGE_LAND_CELL, Engine.LAND_CELL_MESSAGE_LAYOUT);
            Engine.setInt(answer, Engine.LAND_CELL_MESSAGE_LAYOUT, "cell_x", cell.cellX());
            Engine.setInt(answer, Engine.LAND_CELL_MESSAGE_LAYOUT, "cell_z", cell.cellZ());
            Engine.setInt(answer, Engine.LAND_CELL_MESSAGE_LAYOUT, "biome", cell.biome());
            Engine.setInt(answer, Engine.LAND_CELL_MESSAGE_LAYOUT, "ground_height", cell.groundHeight());
            Engine.setInt(answer, Engine.LAND_CELL_MESSAGE_LAYOUT, "trees", cell.trees());
        }
    }

    private void forgetUnansweredCells(ServerStoppedEvent event) {
        unansweredCells.clear();
    }
}
