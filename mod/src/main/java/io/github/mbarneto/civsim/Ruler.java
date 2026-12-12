package io.github.mbarneto.civsim;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

public interface Ruler {
    void tell(MinecraftServer server, Component message);
}
