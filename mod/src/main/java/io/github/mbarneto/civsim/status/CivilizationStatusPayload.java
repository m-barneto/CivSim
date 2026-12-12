package io.github.mbarneto.civsim.status;

import io.github.mbarneto.civsim.CivSim;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public record CivilizationStatusPayload(List<String> lines) implements CustomPacketPayload {
    public static final Type<CivilizationStatusPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(CivSim.MOD_ID, "civilization_status"));
    private static final StreamCodec<ByteBuf, CivilizationStatusPayload> STREAM_CODEC = ByteBufCodecs.STRING_UTF8
            .apply(ByteBufCodecs.list())
            .map(CivilizationStatusPayload::new, CivilizationStatusPayload::lines);
    private static final String NETWORK_VERSION = "1";

    @Override
    public Type<CivilizationStatusPayload> type() {
        return TYPE;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(NETWORK_VERSION).playToClient(TYPE, STREAM_CODEC);
    }
}
