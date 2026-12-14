package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import io.github.mbarneto.civsim.land.LandRequests;
import io.github.mbarneto.civsim.materialize.HarvestedTrees;
import io.github.mbarneto.civsim.materialize.Plots;
import io.github.mbarneto.civsim.scenario.TwoRivalsScenario;
import io.github.mbarneto.civsim.status.CivilizationStatusBroadcast;
import io.github.mbarneto.civsim.watched.CitizenModels;
import io.github.mbarneto.civsim.watched.Watchers;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

@Mod(CivSim.MOD_ID)
public final class CivSim {
    public static final String MOD_ID = "civsim";
    private static final Logger LOGGER = LogUtils.getLogger();

    private static EngineExchange exchange;
    private static Civilizations civilizations;
    private static GoodsCatalogue goodsCatalogue;
    private static PlotKinds plotKinds;

    public CivSim() {
        Module module = getClass().getModule();
        LOGGER.info("CivSim runs in {} (native access enabled: {})", module, module.isNativeAccessEnabled());

        Engine engine = Engine.load();
        LOGGER.info("Engine reports {} Civilizations", engine.civilizationCount());

        exchange = new EngineExchange(engine);
        civilizations = new Civilizations(exchange);
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, event -> {
            exchange.start(event.getServer());
            civilizations.restore(event.getServer(), engine.civilizationCount());
        });
        NeoForge.EVENT_BUS.addListener(exchange::onServerTick);
        NeoForge.EVENT_BUS.addListener(exchange::saveWithTheOverworld);
        NeoForge.EVENT_BUS.addListener(exchange::onServerStopped);
        NeoForge.EVENT_BUS.addListener(civilizations::onServerStopped);
        new RulerNotices(civilizations, exchange);
        LandRequests.register(exchange);
        Watchers.register(exchange);
        CitizenModels.register(exchange);
        Plots.register(exchange);
        HarvestedTrees.register(exchange);
        CivilizationStatusBroadcast.register();
        TwoRivalsScenario.registerIfRequested();

        goodsCatalogue = GoodsCatalogue.read(Engine.dataDirectory());
        plotKinds = PlotKinds.read(Engine.dataDirectory());
    }

    public static EngineExchange exchange() {
        return exchange;
    }

    public static Civilizations civilizations() {
        return civilizations;
    }

    public static GoodsCatalogue goodsCatalogue() {
        return goodsCatalogue;
    }

    public static PlotKinds plotKinds() {
        return plotKinds;
    }
}
