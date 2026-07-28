package ru.liko.pjmbasemod.common.voice;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** Канал рации: общая сеть фракции и командная сеть лидеров. */
public enum RadioChannel {

    /** Общий канал: слышит вся фракция. Доступен любому, кто состоит во фракции. */
    FACTION,
    /** Слышат лидеры отрядов фракции, командир и замы. Им же разрешено вещание. */
    COMMAND;

    public static final StreamCodec<ByteBuf, RadioChannel> STREAM_CODEC =
            ByteBufCodecs.idMapper(i -> values()[i], RadioChannel::ordinal);

    public String translationKey() {
        return "gui.pjmbasemod.radio.channel." + name().toLowerCase(java.util.Locale.ROOT);
    }
}
