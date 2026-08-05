package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.List;

/**
 * S→C: точки развёртывания своей фракции в измерении получателя — для карты мира.
 * Переиспользует {@link DeploymentOptionsPacket.Entry}. Врагу не отправляется вовсе.
 */
public record DeploymentMarkerSyncPacket(List<DeploymentOptionsPacket.Entry> markers)
        implements CustomPacketPayload {

    public static final Type<DeploymentMarkerSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "deployment_marker_sync"));

    public static final StreamCodec<ByteBuf, DeploymentMarkerSyncPacket> STREAM_CODEC =
            StreamCodec.composite(
                    DeploymentOptionsPacket.Entry.STREAM_CODEC.apply(ByteBufCodecs.list()),
                    DeploymentMarkerSyncPacket::markers,
                    DeploymentMarkerSyncPacket::new
            );

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
