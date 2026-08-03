package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: игрок нажал бинд снаряжения. Сервер сам решает, открывать ли экран. */
public record RequestKitPacket() implements CustomPacketPayload {

    public static final RequestKitPacket INSTANCE = new RequestKitPacket();

    public static final Type<RequestKitPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "request_kit"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RequestKitPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
