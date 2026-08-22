package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** S→C: авторитетные параметры placement-режима ралли. */
public record RallyMenuStatusPacket(int placementCooldownSeconds, int buildZoneRadius)
        implements CustomPacketPayload {

    public static final Type<RallyMenuStatusPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "rally_menu_status"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RallyMenuStatusPacket> STREAM_CODEC =
            StreamCodec.of((buffer, packet) -> {
                buffer.writeVarInt(packet.placementCooldownSeconds());
                buffer.writeVarInt(packet.buildZoneRadius());
            }, buffer -> new RallyMenuStatusPacket(buffer.readVarInt(), buffer.readVarInt()));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
