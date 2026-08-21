package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** S→C: сервер подтвердил перелаз/залаз и прислал точную визуальную траекторию. */
public record VaultAnimationPacket(int entityId, long startGameTime, int durationTicks, int movementType, int swingSide,
                                   float handReach, float handTrail, float lift, float travelYaw,
                                   double startX, double startY, double startZ,
                                   double endX, double endY, double endZ,
                                   double gripX, double gripY, double gripZ) implements CustomPacketPayload {

    public static final Type<VaultAnimationPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "vault_animation"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VaultAnimationPacket> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public VaultAnimationPacket decode(RegistryFriendlyByteBuf buffer) {
                    return new VaultAnimationPacket(
                            buffer.readVarInt(), buffer.readLong(), buffer.readVarInt(), buffer.readVarInt(),
                            buffer.readVarInt(), buffer.readFloat(), buffer.readFloat(),
                            buffer.readFloat(), buffer.readFloat(), buffer.readDouble(), buffer.readDouble(),
                            buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                            buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                            buffer.readDouble());
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buffer, VaultAnimationPacket packet) {
                    buffer.writeVarInt(packet.entityId());
                    buffer.writeLong(packet.startGameTime());
                    buffer.writeVarInt(packet.durationTicks());
                    buffer.writeVarInt(packet.movementType());
                    buffer.writeVarInt(packet.swingSide());
                    buffer.writeFloat(packet.handReach());
                    buffer.writeFloat(packet.handTrail());
                    buffer.writeFloat(packet.lift());
                    buffer.writeFloat(packet.travelYaw());
                    buffer.writeDouble(packet.startX());
                    buffer.writeDouble(packet.startY());
                    buffer.writeDouble(packet.startZ());
                    buffer.writeDouble(packet.endX());
                    buffer.writeDouble(packet.endY());
                    buffer.writeDouble(packet.endZ());
                    buffer.writeDouble(packet.gripX());
                    buffer.writeDouble(packet.gripY());
                    buffer.writeDouble(packet.gripZ());
                }
            };

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
