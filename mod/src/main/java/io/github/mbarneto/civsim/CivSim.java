package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(CivSim.MOD_ID)
public final class CivSim {
    public static final String MOD_ID = "civsim";
    private static final Logger LOGGER = LogUtils.getLogger();

    public CivSim() {
        Module module = getClass().getModule();
        LOGGER.info("CivSim runs in {} (native access enabled: {})", module, module.isNativeAccessEnabled());

        Engine engine = Engine.load();
        LOGGER.info("Engine reports {} Civilizations", engine.civilizationCount());

        EngineExchange exchange = new EngineExchange(engine);
        NeoForge.EVENT_BUS.addListener(exchange::onServerStarted);
        NeoForge.EVENT_BUS.addListener(exchange::onServerTick);
        NeoForge.EVENT_BUS.addListener(exchange::onServerStopped);
    }
}
