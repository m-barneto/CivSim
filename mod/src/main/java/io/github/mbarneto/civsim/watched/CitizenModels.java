package io.github.mbarneto.civsim.watched;

import io.github.mbarneto.civsim.Engine;
import io.github.mbarneto.civsim.EngineExchange;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

public final class CitizenModels {
    private record CitizenKey(int civilizationId, int citizenId) {}

    private final Map<CitizenKey, CitizenModel> modelsByCitizen = new HashMap<>();

    private CitizenModels() {}

    public static void register(EngineExchange exchange) {
        CitizenModels citizenModels = new CitizenModels();
        exchange.receive(Engine.MESSAGE_WATCHED_CITIZEN, Engine.CITIZEN_MESSAGE_LAYOUT,
                citizenModels::showWhereTheCitizenIs);
        exchange.receive(Engine.MESSAGE_CIVILIZATION_WATCHED, Engine.CIVILIZATION_WATCHED_MESSAGE_LAYOUT,
                citizenModels::hideOnceNoLongerWatched);
        NeoForge.EVENT_BUS.addListener(citizenModels::forgetModels);
    }

    private void showWhereTheCitizenIs(MinecraftServer server, MemorySegment citizen) {
        StructLayout layout = Engine.CITIZEN_MESSAGE_LAYOUT;
        CitizenKey key = new CitizenKey(Engine.getInt(citizen, layout, "civilization_id"),
                Engine.getInt(citizen, layout, "citizen_id"));
        double x = Engine.getDouble(citizen, layout, "x");
        double z = Engine.getDouble(citizen, layout, "z");
        ServerLevel level = server.overworld();
        BlockPos column = BlockPos.containing(x, 0, z);

        CitizenModel model = modelsByCitizen.get(key);
        if (!level.isPositionEntityTicking(column)) {
            if (model != null) {
                model.discard();
                modelsByCitizen.remove(key);
            }
            return;
        }
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
        if (model != null && model.isAlive()) {
            model.standFacingWhereItHeads(x, surfaceY, z);
            return;
        }
        if (model != null) {
            model.discard();
        }
        CitizenModel newModel = new CitizenModel(level, key.citizenId(), x, surfaceY, z);
        level.addFreshEntity(newModel);
        modelsByCitizen.put(key, newModel);
    }

    private void hideOnceNoLongerWatched(MinecraftServer server, MemorySegment civilizationWatched) {
        StructLayout layout = Engine.CIVILIZATION_WATCHED_MESSAGE_LAYOUT;
        if (Engine.getInt(civilizationWatched, layout, "is_watched") != 0) {
            return;
        }
        int civilizationId = Engine.getInt(civilizationWatched, layout, "civilization_id");
        Iterator<Map.Entry<CitizenKey, CitizenModel>> models = modelsByCitizen.entrySet().iterator();
        while (models.hasNext()) {
            Map.Entry<CitizenKey, CitizenModel> model = models.next();
            if (model.getKey().civilizationId() == civilizationId) {
                model.getValue().discard();
                models.remove();
            }
        }
    }

    private void forgetModels(ServerStoppedEvent event) {
        modelsByCitizen.clear();
    }
}
