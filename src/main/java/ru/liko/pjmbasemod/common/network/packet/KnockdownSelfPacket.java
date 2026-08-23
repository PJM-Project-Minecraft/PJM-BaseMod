package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** S→C: полный HUD-snapshot раненого игрока. */
public record KnockdownSelfPacket(boolean active, int remainingTicks, int callCooldownTicks,
                                  int surrenderUnlockTicks, float surrenderProgress,
                                  boolean reviving, String reviverName, float reviveProgress)
        implements CustomPacketPayload {
    public static final Type<KnockdownSelfPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "knockdown_self"));
    public static final StreamCodec<RegistryFriendlyByteBuf, KnockdownSelfPacket> STREAM_CODEC =
            StreamCodec.of((buf, p) -> {
                buf.writeBoolean(p.active);
                buf.writeVarInt(Math.max(0, p.remainingTicks));
                buf.writeVarInt(Math.max(0, p.callCooldownTicks));
                buf.writeVarInt(Math.max(0, p.surrenderUnlockTicks));
                buf.writeFloat(p.surrenderProgress);
                buf.writeBoolean(p.reviving);
                buf.writeUtf(p.reviverName, 64);
                buf.writeFloat(p.reviveProgress);
            }, buf -> new KnockdownSelfPacket(buf.readBoolean(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readFloat(), buf.readBoolean(), buf.readUtf(64),
                    buf.readFloat()));
    public static KnockdownSelfPacket empty() {
        return new KnockdownSelfPacket(false, 0, 0, 0, 0.0F, false, "", 0.0F);
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
