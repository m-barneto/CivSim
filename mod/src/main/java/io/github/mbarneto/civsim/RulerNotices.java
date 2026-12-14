package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import java.lang.foreign.MemorySegment;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

public final class RulerNotices {
    private static final Logger LOGGER = LogUtils.getLogger();

    private final Civilizations civilizations;

    public RulerNotices(Civilizations civilizations, EngineExchange exchange) {
        this.civilizations = civilizations;
        exchange.receive(Engine.MESSAGE_ORDER_REFUSED, Engine.ORDER_REFUSED_MESSAGE_LAYOUT, this::tellOfRefusedOrder);
        exchange.receive(Engine.MESSAGE_RULER_TOLD, Engine.RULER_TOLD_MESSAGE_LAYOUT, this::tellWhatTheEngineTold);
    }

    private void tellOfRefusedOrder(MinecraftServer server, MemorySegment refusal) {
        int civilizationId = Engine.getInt(refusal, Engine.ORDER_REFUSED_MESSAGE_LAYOUT, "civilization_id");
        tellRuler(server, civilizationId, "The order to " + orderName(Engine.getInt(refusal,
                Engine.ORDER_REFUSED_MESSAGE_LAYOUT, "order_kind")) + " for Civilization " + civilizationId
                + " was refused: " + refusalReasonName(Engine.getInt(refusal, Engine.ORDER_REFUSED_MESSAGE_LAYOUT,
                        "reason")));
    }

    private void tellWhatTheEngineTold(MinecraftServer server, MemorySegment told) {
        int civilizationId = Engine.getInt(told, Engine.RULER_TOLD_MESSAGE_LAYOUT, "civilization_id");
        tellRuler(server, civilizationId, toldExplanation(civilizationId,
                Engine.getInt(told, Engine.RULER_TOLD_MESSAGE_LAYOUT, "reason")));
    }

    private void tellRuler(MinecraftServer server, int civilizationId, String explanation) {
        LOGGER.info(explanation);
        Optional<Civilization> civilization = civilizations.byId(civilizationId);
        if (civilization.isEmpty()) {
            LOGGER.warn("No Ruler was told: Civilization {} was not founded by the mod", civilizationId);
            return;
        }
        civilization.get().ruler().tell(server, Component.literal(explanation));
    }

    private static String orderName(int orderKind) {
        return switch (orderKind) {
            case Engine.MESSAGE_SET_JOB_CITIZENS -> "set how many Citizens work a Job";
            case Engine.MESSAGE_PLACE_PLOT -> "mark a Plot";
            default -> throw new IllegalStateException("CivSim engine refused an order of unknown kind " + orderKind);
        };
    }

    private static String refusalReasonName(int reason) {
        return switch (reason) {
            case Engine.REFUSAL_UNKNOWN_CIVILIZATION -> "there is no such Civilization";
            case Engine.REFUSAL_UNKNOWN_JOB -> "there is no such Job";
            case Engine.REFUSAL_CITIZEN_COUNT_OUT_OF_RANGE -> "the number of Citizens must be between none and all of the Civilization's Citizens";
            case Engine.REFUSAL_PLOT_OVERLAPS_PLOT -> "the Plot would overlap another Plot";
            case Engine.REFUSAL_PLOT_OUTSIDE_TERRITORY -> "the Plot would lie outside the Civilization's Territory";
            case Engine.REFUSAL_PLOT_IN_RIVAL_TERRITORY -> "the Plot would lie in another Civilization's Territory";
            case Engine.REFUSAL_UNKNOWN_PLOT_KIND -> "there is no such kind of Plot";
            default -> throw new IllegalStateException("CivSim engine refused an order for unknown reason " + reason);
        };
    }

    private static String toldExplanation(int civilizationId, int reason) {
        return switch (reason) {
            case Engine.TOLD_NOWHERE_TO_STORE -> "Civilization " + civilizationId
                    + "'s wood gatherers or farmers have nowhere to store: no Cleared Stockpile has room";
            default -> throw new IllegalStateException("CivSim engine told the Ruler of Civilization "
                    + civilizationId + " something for unknown reason " + reason);
        };
    }
}
