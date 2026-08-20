package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** S→C: кратко показывает на земле точное место, где можно развернуть точку сбора. */
public record RallyPlacementHintPacket(double x, double y, double z, float radius, int durationTicks)
        implements CustomPacketPayload {

    public static final Type<RallyPlacementHintPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "rally_placement_hint"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RallyPlacementHintPacket> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public RallyPlacementHintPacket decode(RegistryFriendlyByteBuf buffer) {
                    return new RallyPlacementHintPacket(buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                            buffer.readFloat(), buffer.readVarInt());
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buffer, RallyPlacementHintPacket packet) {
                    buffer.writeDouble(packet.x());
                    buffer.writeDouble(packet.y());
                    buffer.writeDouble(packet.z());
                    buffer.writeFloat(packet.radius());
                    buffer.writeVarInt(packet.durationTicks());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
