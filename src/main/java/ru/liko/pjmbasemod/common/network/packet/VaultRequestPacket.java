package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: игрок нажал прыжок у забора; условия перелаза проверяются на сервере. */
public record VaultRequestPacket(int direction2d) implements CustomPacketPayload {

    public static final Type<VaultRequestPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "vault_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VaultRequestPacket> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public VaultRequestPacket decode(RegistryFriendlyByteBuf buffer) {
                    return new VaultRequestPacket(buffer.readVarInt());
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buffer, VaultRequestPacket packet) {
                    buffer.writeVarInt(packet.direction2d());
                }
            };

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
