package ru.liko.pjmbasemod.common.voice;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** Канал рации: сеть отряда и командная сеть фракции. */
public enum RadioChannel {

    /** Слышат члены своего сквада. Доступен любому, кто в скваде. */
    SQUAD,
    /** Слышат лидеры сквадов фракции, командир и замы. Им же разрешено вещание. */
    COMMAND;

    public static final StreamCodec<ByteBuf, RadioChannel> STREAM_CODEC =
            ByteBufCodecs.idMapper(i -> values()[i], RadioChannel::ordinal);

    public String translationKey() {
        return "gui.pjmbasemod.radio.channel." + name().toLowerCase(java.util.Locale.ROOT);
    }
}
