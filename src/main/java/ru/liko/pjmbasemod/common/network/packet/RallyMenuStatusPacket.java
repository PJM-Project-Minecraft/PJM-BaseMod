package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** S→C: remaining rally placement cooldown in seconds. */
public record RallyMenuStatusPacket(int placementCooldownSeconds) implements CustomPacketPayload {

    public static final Type<RallyMenuStatusPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "rally_menu_status"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RallyMenuStatusPacket> STREAM_CODEC =
            StreamCodec.of((buffer, packet) -> buffer.writeVarInt(packet.placementCooldownSeconds()),
                    buffer -> new RallyMenuStatusPacket(buffer.readVarInt()));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
