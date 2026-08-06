package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * C→S: итог мастера выбора — фракция, роль и (необязательно) отряд.
 *
 * @param squadId     id отряда, в который вступить; {@link #NO_SQUAD} — шаг пропущен
 * @param createSquad игрок выбрал «создать свой отряд» — сервер сам подберёт свободный позывной
 */
public record SubmitFactionSelectionPacket(String teamId, String roleId, int squadId, boolean createSquad)
        implements CustomPacketPayload {

    /** Шаг отряда пропущен — игрок уходит в мир один. */
    public static final int NO_SQUAD = -1;

    public static final Type<SubmitFactionSelectionPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "submit_faction_selection"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SubmitFactionSelectionPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, SubmitFactionSelectionPacket::teamId,
                    ByteBufCodecs.STRING_UTF8, SubmitFactionSelectionPacket::roleId,
                    ByteBufCodecs.INT, SubmitFactionSelectionPacket::squadId,
                    ByteBufCodecs.BOOL, SubmitFactionSelectionPacket::createSquad,
                    SubmitFactionSelectionPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
