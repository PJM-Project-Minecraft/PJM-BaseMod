package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: убрать точку сбора своего отряда. Все права перепроверяются на сервере. */
public record RemoveRallyPacket() implements CustomPacketPayload {

    public static final RemoveRallyPacket INSTANCE = new RemoveRallyPacket();

    public static final Type<RemoveRallyPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "remove_rally"));

    public static final StreamCodec<ByteBuf, RemoveRallyPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
