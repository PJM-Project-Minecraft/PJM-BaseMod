package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * C→S: действие игрока по обучению.
 *
 * @param stepIndex шаг, к которому относится действие; сервер принимает пакет, только если
 *                  это текущий шаг игрока — перескочить цепочку с клиента нельзя
 * @param skip      {@code false} — «выполнил клиентский шаг» (открыл карту),
 *                  {@code true} — «пропустить шаг» (XP не начисляется)
 */
public record TutorialActionPacket(int stepIndex, boolean skip) implements CustomPacketPayload {

    public static final Type<TutorialActionPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "tutorial_action"));

    public static final StreamCodec<ByteBuf, TutorialActionPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, TutorialActionPacket::stepIndex,
            ByteBufCodecs.BOOL, TutorialActionPacket::skip,
            TutorialActionPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
