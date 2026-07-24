package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.UUID;

/** Клиент → сервер: мгновенно завершить ремонт техники в очереди за очки SUPPLY склада. */
public record GarageInstantRepairPacket(UUID entryId) implements CustomPacketPayload {

    public static final Type<GarageInstantRepairPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "garage_instant_repair"));

    public static final StreamCodec<RegistryFriendlyByteBuf, GarageInstantRepairPacket> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, GarageInstantRepairPacket::entryId,
                    GarageInstantRepairPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
