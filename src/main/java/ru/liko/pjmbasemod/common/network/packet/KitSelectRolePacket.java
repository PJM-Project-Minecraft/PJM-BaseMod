package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * C→S: <b>предпросмотр</b> роли на экране кита. Роль не назначается: сервер отвечает снимком
 * с пулами и сохранённым лоадаутом этой роли, а кулдаун и лимит смены тратятся только по
 * «Экипировать» ({@code KitApplyPacket}) — иначе листание классов сжигало бы кулдаун.
 */
public record KitSelectRolePacket(String roleId) implements CustomPacketPayload {

    public static final Type<KitSelectRolePacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "kit_select_role"));

    public static final StreamCodec<ByteBuf, KitSelectRolePacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64), KitSelectRolePacket::roleId,
            KitSelectRolePacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
