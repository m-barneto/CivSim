package io.github.mbarneto.civsim.scenario;

import com.mojang.logging.LogUtils;
import io.github.mbarneto.civsim.AiRuler;
import io.github.mbarneto.civsim.CivSim;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;

public final class TwoRivalsScenario {
    public static final String LEVEL_ID = "civsim-two-rivals";
    public static final long SEED = 5;

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SCENARIO_PROPERTY = "civsim.scenario";
    private static final String SCENARIO_NAME = "two-rivals";
    private static final int FIRST_SETTLEMENT_X = -116;
    private static final int FIRST_SETTLEMENT_Z = -48;
    private static final int SECOND_SETTLEMENT_X = 52;
    private static final int SECOND_SETTLEMENT_Z = -48;
    private static final double CAMERA_X = -26.5;
    private static final double CAMERA_Y = 122;
    private static final double CAMERA_Z = -110.5;
    private static final float CAMERA_YAW = 0;
    private static final float CAMERA_PITCH = 40;

    private TwoRivalsScenario() {}

    public static boolean isRequested() {
        String requestedScenario = System.getProperty(SCENARIO_PROPERTY);
        if (requestedScenario == null) {
            return false;
        }
        if (!requestedScenario.equals(SCENARIO_NAME)) {
            throw new IllegalStateException("System property " + SCENARIO_PROPERTY + " names the unknown scenario '"
                    + requestedScenario + "'; the only scenario is '" + SCENARIO_NAME + "'");
        }
        return true;
    }

    public static void registerIfRequested() {
        if (isRequested()) {
            NeoForge.EVENT_BUS.addListener(TwoRivalsScenario::foundRivalsAndPlaceCamera);
            LOGGER.info("Scenario {} requested: two AI-led Civilizations are founded when the player joins",
                    SCENARIO_NAME);
        }
    }

    private static void foundRivalsAndPlaceCamera(PlayerEvent.PlayerLoggedInEvent event) {
        if (CivSim.civilizations().anyFoundedOrOrdered()) {
            return;
        }
        ServerPlayer player = (ServerPlayer) event.getEntity();
        CivSim.civilizations().found(FIRST_SETTLEMENT_X, FIRST_SETTLEMENT_Z, new AiRuler(), civilization -> {});
        CivSim.civilizations().found(SECOND_SETTLEMENT_X, SECOND_SETTLEMENT_Z, new AiRuler(), civilization -> {});
        player.teleportTo(player.level(), CAMERA_X, CAMERA_Y, CAMERA_Z, Set.of(), CAMERA_YAW, CAMERA_PITCH, true);
        LOGGER.info("Scenario {}: {} placed as a {} at ({}, {}, {}) facing yaw {} pitch {}, looking down on the"
                        + " Settlements at ({}, {}) and ({}, {})", SCENARIO_NAME, player.getGameProfile().name(),
                player.gameMode(), CAMERA_X, CAMERA_Y, CAMERA_Z, CAMERA_YAW, CAMERA_PITCH, FIRST_SETTLEMENT_X,
                FIRST_SETTLEMENT_Z, SECOND_SETTLEMENT_X, SECOND_SETTLEMENT_Z);
    }
}
