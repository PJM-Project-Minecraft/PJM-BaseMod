package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.faction.OrderType;

/**
 * C→S: установка приказа фракции. Для {@link OrderType#TEXT} значим {@code text},
 * для боевых — {@code targetPointId}.
 */
public record SetFactionOrderPacket(OrderType orderType, String text, String targetPointId, int ttlMinutes)
        implements CustomPacketPayload {

    public static SetFactionOrderPacket text(String text, int ttlMinutes) {
        return new SetFactionOrderPacket(OrderType.TEXT, text, "", ttlMinutes);
    }

    public static SetFactionOrderPacket combat(OrderType type, String pointId, int ttlMinutes) {
        return new SetFactionOrderPacket(type, "", pointId, ttlMinutes);
    }

    public static final Type<SetFactionOrderPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "set_faction_order"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SetFactionOrderPacket> STREAM_CODEC =
            StreamCodec.composite(
                    OrderType.STREAM_CODEC, SetFactionOrderPacket::orderType,
                    ByteBufCodecs.STRING_UTF8, SetFactionOrderPacket::text,
                    ByteBufCodecs.STRING_UTF8, SetFactionOrderPacket::targetPointId,
                    ByteBufCodecs.VAR_INT, SetFactionOrderPacket::ttlMinutes,
                    SetFactionOrderPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
