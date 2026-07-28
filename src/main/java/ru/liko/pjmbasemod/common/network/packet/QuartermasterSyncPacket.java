package ru.liko.pjmbasemod.common.network.packet;

import java.util.List;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * S→C: кладовщики, доступные фракции получателя — постоянный слой на карте мира.
 * Чужих кладовщиков (с ограничением по другой команде) в пакет не кладём: враг не должен
 * видеть их позиции.
 */
public record QuartermasterSyncPacket(List<Entry> entries) implements CustomPacketPayload {

    public static final Type<QuartermasterSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "quartermaster_sync"));

    public static final StreamCodec<ByteBuf, QuartermasterSyncPacket> STREAM_CODEC = StreamCodec.composite(
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), QuartermasterSyncPacket::entries,
            QuartermasterSyncPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** @param label подпись на карте (имя NPC или пустая строка) */
    public record Entry(String dim, int x, int z, String label) {

        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Entry::dim,
                ByteBufCodecs.VAR_INT, Entry::x,
                ByteBufCodecs.VAR_INT, Entry::z,
                ByteBufCodecs.STRING_UTF8, Entry::label,
                Entry::new);
    }
}
