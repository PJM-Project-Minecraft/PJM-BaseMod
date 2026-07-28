package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.UUID;

/** C→S: командир/зам с правом APPROVE_SUPPLY одобряет ({@code approve=true}) или отклоняет заявку. */
public record ManageFactionSupplyPacket(UUID requestId, boolean approve) implements CustomPacketPayload {

    public static final Type<ManageFactionSupplyPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "manage_faction_supply"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ManageFactionSupplyPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, packet -> packet.requestId().toString(),
                    ByteBufCodecs.BOOL, ManageFactionSupplyPacket::approve,
                    (requestId, approve) -> new ManageFactionSupplyPacket(UUID.fromString(requestId), approve));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
