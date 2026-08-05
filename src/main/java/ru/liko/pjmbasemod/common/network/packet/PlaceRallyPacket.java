package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: поставить точку сбора под ноги. Все проверки — на сервере. */
public record PlaceRallyPacket() implements CustomPacketPayload {

    public static final PlaceRallyPacket INSTANCE = new PlaceRallyPacket();

    public static final Type<PlaceRallyPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "place_rally"));

    public static final StreamCodec<ByteBuf, PlaceRallyPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
