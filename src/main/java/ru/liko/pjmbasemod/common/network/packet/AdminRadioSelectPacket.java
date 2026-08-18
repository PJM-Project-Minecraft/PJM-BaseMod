package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: выбор фракции, к радиосети которой подключается администратор. */
public record AdminRadioSelectPacket(String teamId) implements CustomPacketPayload {

    public static final Type<AdminRadioSelectPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "admin_radio_select"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AdminRadioSelectPacket> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, AdminRadioSelectPacket::teamId,
                    AdminRadioSelectPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
