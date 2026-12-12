package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import java.lang.foreign.MemorySegment;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

public final class RefusedOrders {
    private static final Logger LOGGER = LogUtils.getLogger();

    private final Civilizations civilizations;

    public RefusedOrders(Civilizations civilizations, EngineExchange exchange) {
        this.civilizations = civilizations;
        exchange.receive(Engine.MESSAGE_ORDER_REFUSED, Engine.ORDER_REFUSED_MESSAGE_LAYOUT, this::tellRuler);
    }

    private void tellRuler(MinecraftServer server, MemorySegment refusal) {
        int civilizationId = Engine.getInt(refusal, Engine.ORDER_REFUSED_MESSAGE_LAYOUT, "civilization_id");
        String explanation = "The order to " + orderName(Engine.getInt(refusal, Engine.ORDER_REFUSED_MESSAGE_LAYOUT,
                "order_kind")) + " for Civilization " + civilizationId + " was refused: "
                + reasonName(Engine.getInt(refusal, Engine.ORDER_REFUSED_MESSAGE_LAYOUT, "reason"));
        LOGGER.info(explanation);

        Optional<Civilization> civilization = civilizations.byId(civilizationId);
        if (civilization.isEmpty()) {
            LOGGER.warn("No Ruler was told of the refused order: Civilization {} was not founded by the mod",
                    civilizationId);
            return;
        }
        civilization.get().ruler().tell(server, Component.literal(explanation));
    }

    private static String orderName(int orderKind) {
        return switch (orderKind) {
            case Engine.MESSAGE_SET_JOB_CITIZENS -> "set how many Citizens work a Job";
            case Engine.MESSAGE_PLACE_HOUSE_PLOT -> "place a house Plot";
            default -> throw new IllegalStateException("CivSim engine refused an order of unknown kind " + orderKind);
        };
    }

    private static String reasonName(int reason) {
        return switch (reason) {
            case Engine.REFUSAL_UNKNOWN_CIVILIZATION -> "there is no such Civilization";
            case Engine.REFUSAL_UNKNOWN_JOB -> "there is no such Job";
            case Engine.REFUSAL_CITIZEN_COUNT_OUT_OF_RANGE -> "the number of Citizens must be between none and all of the Civilization's Citizens";
            case Engine.REFUSAL_PLOT_OVERLAPS_PLOT -> "the Plot would overlap another Plot";
            case Engine.REFUSAL_PLOT_OUTSIDE_TERRITORY -> "the Plot would lie outside the Civilization's Territory";
            case Engine.REFUSAL_PLOT_IN_RIVAL_TERRITORY -> "the Plot would lie in another Civilization's Territory";
            default -> throw new IllegalStateException("CivSim engine refused an order for unknown reason " + reason);
        };
    }
}
