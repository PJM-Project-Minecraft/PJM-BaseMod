package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.kit.KitAdminSnapshot;

/** S→C: состояние редактора китов — открыть экран либо обновить уже открытый. */
public record KitAdminSyncPacket(KitAdminSnapshot snapshot) implements CustomPacketPayload {

    public static final Type<KitAdminSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "kit_admin_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, KitAdminSyncPacket> STREAM_CODEC =
            StreamCodec.of((buf, packet) -> KitAdminSnapshot.write(buf, packet.snapshot),
                           buf -> new KitAdminSyncPacket(KitAdminSnapshot.read(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
