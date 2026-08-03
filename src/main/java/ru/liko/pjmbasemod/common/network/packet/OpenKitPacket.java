package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.kit.KitSnapshot;

/** S→C: открыть экран снаряжения с этим снимком. */
public record OpenKitPacket(KitSnapshot snapshot) implements CustomPacketPayload {

    public static final Type<OpenKitPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "open_kit"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenKitPacket> STREAM_CODEC =
            StreamCodec.of((buf, packet) -> KitSnapshot.write(buf, packet.snapshot),
                           buf -> new OpenKitPacket(KitSnapshot.read(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
