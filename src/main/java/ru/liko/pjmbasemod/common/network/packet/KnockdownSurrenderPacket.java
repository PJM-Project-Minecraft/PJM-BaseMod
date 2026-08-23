package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: начало либо отмена удержания surrender. */
public record KnockdownSurrenderPacket(boolean active) implements CustomPacketPayload {
    public static final Type<KnockdownSurrenderPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "knockdown_surrender"));
    public static final StreamCodec<RegistryFriendlyByteBuf, KnockdownSurrenderPacket> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL, KnockdownSurrenderPacket::active,
                    KnockdownSurrenderPacket::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
