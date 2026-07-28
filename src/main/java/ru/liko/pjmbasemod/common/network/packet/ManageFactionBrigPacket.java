package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.UUID;

/** C→S: посадить на гауптвахту ({@code minutes > 0}) или освободить ({@code minutes = 0}). */
public record ManageFactionBrigPacket(UUID targetId, int minutes, String reason)
        implements CustomPacketPayload {

    public static final Type<ManageFactionBrigPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "manage_faction_brig"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ManageFactionBrigPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, packet -> packet.targetId().toString(),
                    ByteBufCodecs.VAR_INT, ManageFactionBrigPacket::minutes,
                    ByteBufCodecs.STRING_UTF8, ManageFactionBrigPacket::reason,
                    (targetId, minutes, reason) ->
                            new ManageFactionBrigPacket(UUID.fromString(targetId), minutes, reason));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
