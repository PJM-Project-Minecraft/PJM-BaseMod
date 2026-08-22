package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** S→C: признанная сервером цель и прогресс реанимирующего. */
public record KnockdownReviverPacket(boolean active, int bodyEntityId, float progress,
                                     int remainingTicks) implements CustomPacketPayload {
    public static final Type<KnockdownReviverPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "knockdown_reviver"));
    public static final StreamCodec<RegistryFriendlyByteBuf, KnockdownReviverPacket> STREAM_CODEC =
            StreamCodec.of((buf, p) -> {
                buf.writeBoolean(p.active);
                buf.writeVarInt(p.bodyEntityId);
                buf.writeFloat(p.progress);
                buf.writeVarInt(Math.max(0, p.remainingTicks));
            }, buf -> new KnockdownReviverPacket(buf.readBoolean(), buf.readVarInt(),
                    buf.readFloat(), buf.readVarInt()));
    public static KnockdownReviverPacket empty() {
        return new KnockdownReviverPacket(false, -1, 0.0F, 0);
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
