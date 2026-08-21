package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: установить отдельный поддон с БК. Координата и коллизии определяются сервером. */
public record PlaceAmmoPalletPacket() implements CustomPacketPayload {

    public static final PlaceAmmoPalletPacket INSTANCE = new PlaceAmmoPalletPacket();

    public static final Type<PlaceAmmoPalletPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "place_ammo_pallet"));

    public static final StreamCodec<ByteBuf, PlaceAmmoPalletPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
