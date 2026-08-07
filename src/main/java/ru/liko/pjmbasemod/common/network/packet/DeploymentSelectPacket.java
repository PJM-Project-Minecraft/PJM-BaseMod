package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.UUID;

/**
 * C→S: выбор точки развёртывания с экрана смерти. Сервер сам вызывает респавн,
 * когда задержка истекла — клиент {@code respawn()} больше не дёргает.
 *
 * @param kind id из {@code DeploymentKind}
 * @param id   носитель рации или ралли; для базы — нулевой UUID
 */
public record DeploymentSelectPacket(int kind, UUID id) implements CustomPacketPayload {

    /** Заглушка для базы: у неё нет идентификатора точки. */
    public static final UUID NONE = new UUID(0L, 0L);

    public static final Type<DeploymentSelectPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "deployment_select"));

    public static final StreamCodec<ByteBuf, DeploymentSelectPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, DeploymentSelectPacket::kind,
                    UUIDUtil.STREAM_CODEC, DeploymentSelectPacket::id,
                    DeploymentSelectPacket::new
            );

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
