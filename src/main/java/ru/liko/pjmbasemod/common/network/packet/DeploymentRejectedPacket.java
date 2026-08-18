package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.deploy.DeploymentKind;

/** S→C: выбранная точка успела стать недоступной, игрок остаётся на экране развёртывания. */
public record DeploymentRejectedPacket(int kind) implements CustomPacketPayload {

    public static final Type<DeploymentRejectedPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "deployment_rejected"));

    public static final StreamCodec<ByteBuf, DeploymentRejectedPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, DeploymentRejectedPacket::kind,
                    DeploymentRejectedPacket::new
            );

    public Component message() {
        String key = switch (DeploymentKind.byId(kind)) {
            case RADIO -> "pjmbasemod.deployment.unavailable.radio";
            case RALLY -> "pjmbasemod.deployment.unavailable.rally";
            case BASE -> "pjmbasemod.deployment.unavailable.generic";
        };
        return Component.translatable(key);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
