package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/** C→S: контекстное действие по F с сущностью под прицелом. */
public record ContextInteractPacket(int entityId, boolean secondaryAction) implements CustomPacketPayload {

    public static final Type<ContextInteractPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "context_interact"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ContextInteractPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, ContextInteractPacket::entityId,
                    ByteBufCodecs.BOOL, ContextInteractPacket::secondaryAction,
                    ContextInteractPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
