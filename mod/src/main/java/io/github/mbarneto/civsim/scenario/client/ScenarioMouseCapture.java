package io.github.mbarneto.civsim.scenario.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import io.github.mbarneto.civsim.CivSim;
import io.github.mbarneto.civsim.scenario.TwoRivalsScenario;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.slf4j.Logger;

@EventBusSubscriber(modid = CivSim.MOD_ID, value = Dist.CLIENT)
public final class ScenarioMouseCapture {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean IS_SCENARIO = TwoRivalsScenario.isRequested();
    private static final KeyMapping TOGGLE_KEY = new KeyMapping("key.civsim.toggle_mouse_capture",
            InputConstants.Type.KEYBOARD, InputConstants.KEY_M, KeyMapping.Category.MISC);

    private static boolean isGrabRequestedByKey = false;

    private ScenarioMouseCapture() {}

    public static boolean mayGrabMouse() {
        return !IS_SCENARIO || isGrabRequestedByKey;
    }

    @SubscribeEvent
    public static void registerToggleKey(RegisterKeyMappingsEvent event) {
        if (IS_SCENARIO) {
            event.register(TOGGLE_KEY);
        }
    }

    @SubscribeEvent
    public static void toggleCaptureOnKeyPress(ClientTickEvent.Post event) {
        if (!IS_SCENARIO) {
            return;
        }
        MouseHandler mouseHandler = Minecraft.getInstance().mouseHandler;
        while (TOGGLE_KEY.consumeClick()) {
            if (mouseHandler.isMouseGrabbed()) {
                mouseHandler.releaseMouse();
            } else {
                isGrabRequestedByKey = true;
                mouseHandler.grabMouse();
                isGrabRequestedByKey = false;
            }
            LOGGER.info("Scenario mouse capture toggled: the mouse is now {}",
                    mouseHandler.isMouseGrabbed() ? "captured" : "free");
        }
    }
}
