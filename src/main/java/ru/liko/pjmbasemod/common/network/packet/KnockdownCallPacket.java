package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: раненый явно позвал медика. */
public record KnockdownCallPacket() implements CustomPacketPayload {
    public static final KnockdownCallPacket INSTANCE = new KnockdownCallPacket();
    public static final Type<KnockdownCallPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "knockdown_call"));
    public static final StreamCodec<RegistryFriendlyByteBuf, KnockdownCallPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
