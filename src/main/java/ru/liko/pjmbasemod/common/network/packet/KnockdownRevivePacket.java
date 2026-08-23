package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: keepalive или отмена удержания contextual F над телом. */
public record KnockdownRevivePacket(int bodyEntityId, boolean active) implements CustomPacketPayload {
    public static final Type<KnockdownRevivePacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "knockdown_revive"));
    public static final StreamCodec<RegistryFriendlyByteBuf, KnockdownRevivePacket> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, KnockdownRevivePacket::bodyEntityId,
                    ByteBufCodecs.BOOL, KnockdownRevivePacket::active, KnockdownRevivePacket::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
