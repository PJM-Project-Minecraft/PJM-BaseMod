package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** S→C: серверный ответ, доступен ли игроку экран выбора снаряжения прямо сейчас. */
public record KitMenuAvailabilityPacket(boolean available) implements CustomPacketPayload {
    public static final Type<KitMenuAvailabilityPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "kit_menu_availability"));

    public static final StreamCodec<RegistryFriendlyByteBuf, KitMenuAvailabilityPacket> STREAM_CODEC =
            StreamCodec.of(KitMenuAvailabilityPacket::write, KitMenuAvailabilityPacket::read);

    private static void write(RegistryFriendlyByteBuf buf, KitMenuAvailabilityPacket packet) {
        buf.writeBoolean(packet.available);
    }

    private static KitMenuAvailabilityPacket read(RegistryFriendlyByteBuf buf) {
        return new KitMenuAvailabilityPacket(buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
