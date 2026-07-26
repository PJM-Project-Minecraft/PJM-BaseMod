package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.voice.RadioChannel;

public record RadioSwitchPacket(boolean isPressed, RadioChannel channel) implements CustomPacketPayload {

    public static final Type<RadioSwitchPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "radio_switch"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RadioSwitchPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, RadioSwitchPacket::isPressed,
                    RadioChannel.STREAM_CODEC, RadioSwitchPacket::channel,
                    RadioSwitchPacket::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
