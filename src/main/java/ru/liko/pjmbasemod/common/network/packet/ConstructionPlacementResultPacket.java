package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** S→C: сервер принял объект либо отклонил его с устойчивой причиной. */
public record ConstructionPlacementResultPacket(int kind, boolean accepted, int failure)
        implements CustomPacketPayload {

    public static final Type<ConstructionPlacementResultPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "construction_placement_result"));
    public static final StreamCodec<ByteBuf, ConstructionPlacementResultPacket> STREAM_CODEC =
            StreamCodec.of((buffer, packet) -> {
                buffer.writeByte(packet.kind);
                buffer.writeBoolean(packet.accepted);
                buffer.writeByte(packet.failure);
            }, buffer -> new ConstructionPlacementResultPacket(
                    buffer.readUnsignedByte(), buffer.readBoolean(), buffer.readUnsignedByte()));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
