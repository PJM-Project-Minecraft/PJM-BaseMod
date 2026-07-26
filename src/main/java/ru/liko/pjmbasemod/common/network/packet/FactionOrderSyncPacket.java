package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.faction.OrderType;

/**
 * S→C: текущий приказ фракции.
 *
 * @param targetName имя целевой точки дублируется здесь, чтобы плашка не зависела от того,
 *                   доехал ли до клиента снапшот точек захвата
 */
public record FactionOrderSyncPacket(
        boolean active,
        OrderType orderType,
        String text,
        String targetPointId,
        String targetName,
        String author,
        int teamColor,
        int secondsRemaining
) implements CustomPacketPayload {

    public static FactionOrderSyncPacket empty(int teamColor) {
        return new FactionOrderSyncPacket(false, OrderType.TEXT, "", "", "", "", teamColor, 0);
    }

    public static final Type<FactionOrderSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "faction_order_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FactionOrderSyncPacket> STREAM_CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeBoolean(packet.active());
                buf.writeVarInt(packet.orderType().ordinal());
                buf.writeUtf(packet.text());
                buf.writeUtf(packet.targetPointId());
                buf.writeUtf(packet.targetName());
                buf.writeUtf(packet.author());
                buf.writeVarInt(packet.teamColor());
                buf.writeInt(packet.secondsRemaining());
            },
            buf -> new FactionOrderSyncPacket(
                    buf.readBoolean(),
                    OrderType.values()[buf.readVarInt()],
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readVarInt(),
                    buf.readInt()
            )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
