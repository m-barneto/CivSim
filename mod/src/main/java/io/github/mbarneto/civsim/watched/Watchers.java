package io.github.mbarneto.civsim.watched;

import io.github.mbarneto.civsim.Engine;
import io.github.mbarneto.civsim.EngineExchange;
import java.lang.foreign.MemorySegment;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class Watchers {
    private final EngineExchange exchange;

    private Watchers(EngineExchange exchange) {
        this.exchange = exchange;
    }

    public static void register(EngineExchange exchange) {
        NeoForge.EVENT_BUS.addListener(new Watchers(exchange)::tellEngineWherePlayersAre);
    }

    private void tellEngineWherePlayersAre(ServerTickEvent.Pre event) {
        List<ServerPlayer> players = event.getServer().overworld().players();
        MemorySegment announcement = exchange.queue(Engine.MESSAGE_WATCHERS, Engine.WATCHERS_MESSAGE_LAYOUT);
        Engine.setInt(announcement, Engine.WATCHERS_MESSAGE_LAYOUT, "watcher_count", players.size());
        for (ServerPlayer player : players) {
            MemorySegment watcher = exchange.queue(Engine.MESSAGE_WATCHER, Engine.WATCHER_MESSAGE_LAYOUT);
            Engine.setDouble(watcher, Engine.WATCHER_MESSAGE_LAYOUT, "x", player.getX());
            Engine.setDouble(watcher, Engine.WATCHER_MESSAGE_LAYOUT, "z", player.getZ());
        }
    }
}
