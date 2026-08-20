package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: начало, keepalive или завершение удержания ЛКМ аптечкой на союзнике. */
public record MedkitUsePacket(int entityId, boolean active) implements CustomPacketPayload {

    public static final Type<MedkitUsePacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "medkit_use"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MedkitUsePacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, MedkitUsePacket::entityId,
                    ByteBufCodecs.BOOL, MedkitUsePacket::active,
                    MedkitUsePacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
