package io.github.mbarneto.civsim;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

public sealed interface Ruler permits PlayerRuler, AiRuler {
    void tell(MinecraftServer server, Component message);
}
