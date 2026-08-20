package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: asks for the placement cooldown displayed in the rally radial menu. */
public record RequestRallyMenuStatusPacket() implements CustomPacketPayload {

    public static final RequestRallyMenuStatusPacket INSTANCE = new RequestRallyMenuStatusPacket();
    public static final Type<RequestRallyMenuStatusPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "request_rally_menu_status"));
    public static final StreamCodec<ByteBuf, RequestRallyMenuStatusPacket> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
