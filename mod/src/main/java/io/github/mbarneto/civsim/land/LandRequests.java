package io.github.mbarneto.civsim.land;

import io.github.mbarneto.civsim.Engine;
import io.github.mbarneto.civsim.EngineExchange;
import java.lang.foreign.MemorySegment;
import net.minecraft.server.MinecraftServer;

public final class LandRequests {
    private LandRequests() {}

    public static void register(EngineExchange exchange) {
        exchange.receive(Engine.MESSAGE_LAND_REQUEST, Engine.LAND_REQUEST_MESSAGE_LAYOUT,
                LandRequests::leaveUnanswered);
    }

    private static void leaveUnanswered(MinecraftServer server, MemorySegment landRequest) {}
}
