package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * C→S: голос игрока за сценарий следующего раунда, с экрана итогов. Переголосовать можно —
 * сервер держит по одному голосу на игрока и просто перезаписывает его.
 */
public record MatchVotePacket(String scenarioId) implements CustomPacketPayload {

    public static final Type<MatchVotePacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "match_vote"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MatchVotePacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, packet) -> buf.writeUtf(packet.scenarioId()),
                    buf -> new MatchVotePacket(buf.readUtf()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
