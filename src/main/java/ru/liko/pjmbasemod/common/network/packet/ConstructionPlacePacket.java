package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: подтверждение конкретного кандидата общего режима размещения. */
public record ConstructionPlacePacket(int kind, double x, double y, double z, float yaw)
        implements CustomPacketPayload {

    public static final Type<ConstructionPlacePacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "construction_place"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConstructionPlacePacket> STREAM_CODEC =
            StreamCodec.of((buffer, packet) -> {
                buffer.writeVarInt(packet.kind);
                buffer.writeDouble(packet.x);
                buffer.writeDouble(packet.y);
                buffer.writeDouble(packet.z);
                buffer.writeFloat(packet.yaw);
            }, buffer -> new ConstructionPlacePacket(buffer.readVarInt(), buffer.readDouble(),
                    buffer.readDouble(), buffer.readDouble(), buffer.readFloat()));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
