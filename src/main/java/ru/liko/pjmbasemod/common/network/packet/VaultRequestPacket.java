package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: игрок нажал прыжок у забора; условия перелаза проверяются на сервере. */
public record VaultRequestPacket() implements CustomPacketPayload {

    public static final VaultRequestPacket INSTANCE = new VaultRequestPacket();
    public static final Type<VaultRequestPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "vault_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VaultRequestPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
