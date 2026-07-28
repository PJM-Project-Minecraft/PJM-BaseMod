package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * S→C: текущий шаг обучения и позиция его цели на карте.
 *
 * @param stepIndex индекс шага; {@code TutorialStep.DONE_INDEX} — обучение пройдено
 * @param hasTarget есть ли у шага точка на карте (иначе координаты игнорируются)
 * @param targetDim измерение цели ({@code level.dimension().location().toString()})
 */
public record TutorialSyncPacket(int stepIndex, boolean hasTarget, String targetDim,
                                 int targetX, int targetZ) implements CustomPacketPayload {

    public static final Type<TutorialSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "tutorial_sync"));

    public static final StreamCodec<ByteBuf, TutorialSyncPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, TutorialSyncPacket::stepIndex,
            ByteBufCodecs.BOOL, TutorialSyncPacket::hasTarget,
            ByteBufCodecs.STRING_UTF8, TutorialSyncPacket::targetDim,
            ByteBufCodecs.VAR_INT, TutorialSyncPacket::targetX,
            ByteBufCodecs.VAR_INT, TutorialSyncPacket::targetZ,
            TutorialSyncPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
