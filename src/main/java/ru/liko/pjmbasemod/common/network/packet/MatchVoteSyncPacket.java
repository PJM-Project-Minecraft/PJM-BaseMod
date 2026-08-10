package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;

/**
 * S→C: счётчики голосов за сценарий следующего раунда. Порядок значений совпадает с
 * {@code MatchResultsPacket.candidates()} — id повторно не гоняем.
 *
 * <p>Адресный: {@code myVote} персонален получателю, по нему экран подсвечивает выбор.
 * Рассылается на каждое изменение — за фазу итогов голосов десятки, троттлить нечего.</p>
 */
public record MatchVoteSyncPacket(List<Integer> votes, String myVote) implements CustomPacketPayload {

    public static final Type<MatchVoteSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "match_vote_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MatchVoteSyncPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, packet) -> {
                        buf.writeVarInt(packet.votes().size());
                        for (Integer count : packet.votes()) buf.writeVarInt(count);
                        buf.writeUtf(packet.myVote());
                    },
                    buf -> {
                        int count = buf.readVarInt();
                        List<Integer> votes = new ArrayList<>(count);
                        for (int i = 0; i < count; i++) votes.add(buf.readVarInt());
                        return new MatchVoteSyncPacket(List.copyOf(votes), buf.readUtf());
                    });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
