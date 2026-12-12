package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

public record AiRuler() implements Ruler {
    private static final Logger LOGGER = LogUtils.getLogger();

    @Override
    public void tell(MinecraftServer server, Component message) {
        LOGGER.info("An AI Ruler was told: {}", message.getString());
    }
}
