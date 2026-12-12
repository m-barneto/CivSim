package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

public record PlayerRuler(UUID playerId) implements Ruler {
    private static final Logger LOGGER = LogUtils.getLogger();

    @Override
    public void tell(MinecraftServer server, Component message) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (player == null) {
            LOGGER.info("Ruler {} is offline and was not told: {}", playerId, message.getString());
            return;
        }
        player.sendSystemMessage(message);
    }
}
