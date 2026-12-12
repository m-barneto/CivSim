package io.github.mbarneto.civsim.status.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import io.github.mbarneto.civsim.CivSim;
import io.github.mbarneto.civsim.scenario.TwoRivalsScenario;
import io.github.mbarneto.civsim.status.CivilizationStatusPayload;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;

@EventBusSubscriber(modid = CivSim.MOD_ID, value = Dist.CLIENT)
public final class CivilizationStatusOverlay {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Identifier LAYER_ID = Identifier.fromNamespaceAndPath(CivSim.MOD_ID, "civilization_status");
    private static final KeyMapping TOGGLE_KEY = new KeyMapping("key.civsim.toggle_status_overlay",
            InputConstants.Type.KEYBOARD, InputConstants.KEY_O, KeyMapping.Category.MISC);
    private static final int MARGIN = 2;
    private static final int PADDING = 3;
    private static final int BACKGROUND_COLOUR = 0xA0000000;
    private static final int TEXT_COLOUR = 0xFFFFFFFF;

    private static boolean isShown = TwoRivalsScenario.isRequested();
    private static List<String> lines = List.of();

    private CivilizationStatusOverlay() {}

    @SubscribeEvent
    public static void registerPayloadHandler(RegisterClientPayloadHandlersEvent event) {
        event.register(CivilizationStatusPayload.TYPE, CivilizationStatusOverlay::showStatus);
    }

    @SubscribeEvent
    public static void registerLayer(RegisterHudLayersEvent event) {
        event.registerAboveAll(LAYER_ID, CivilizationStatusOverlay::render);
    }

    @SubscribeEvent
    public static void registerToggleKey(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_KEY);
    }

    @SubscribeEvent
    public static void toggleOnKeyPress(ClientTickEvent.Post event) {
        while (TOGGLE_KEY.consumeClick()) {
            isShown = !isShown;
            LOGGER.info("Civilization status overlay {}", isShown ? "shown" : "hidden");
        }
    }

    @SubscribeEvent
    public static void forgetStatus(ClientPlayerNetworkEvent.LoggingOut event) {
        lines = List.of();
    }

    private static void showStatus(CivilizationStatusPayload payload, IPayloadContext context) {
        if (lines.isEmpty()) {
            LOGGER.info("First Civilization status received: {} lines, overlay {}", payload.lines().size(),
                    isShown ? "shown" : "hidden");
        }
        lines = payload.lines();
    }

    private static void render(GuiGraphicsExtractor graphics) {
        if (!isShown || lines.isEmpty()) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        int widestLine = lines.stream().mapToInt(font::width).max().orElseThrow();
        graphics.fill(MARGIN, MARGIN, MARGIN + 2 * PADDING + widestLine,
                MARGIN + 2 * PADDING + lines.size() * font.lineHeight, BACKGROUND_COLOUR);
        for (int index = 0; index < lines.size(); index++) {
            graphics.text(font, lines.get(index), MARGIN + PADDING, MARGIN + PADDING + index * font.lineHeight,
                    TEXT_COLOUR, true);
        }
    }
}
