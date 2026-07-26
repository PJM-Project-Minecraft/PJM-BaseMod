package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.List;

/**
 * S→C: состояние сквадов фракции игрока.
 *
 * @param mySquadId  id сквада игрока или -1, если он вне сквада
 * @param members    ники состава своего сквада (пусто, если вне сквада); первый — лидер
 */
public record SquadSyncPacket(boolean enabled, List<Entry> squads, int mySquadId,
                              boolean amLeader, List<String> members) implements CustomPacketPayload {

    /** @param invited есть ли у получателя действующее приглашение в этот сквад */
    public record Entry(int id, String callsign, String leaderName, int size, boolean open, boolean invited) {
        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Entry::id,
                ByteBufCodecs.STRING_UTF8, Entry::callsign,
                ByteBufCodecs.STRING_UTF8, Entry::leaderName,
                ByteBufCodecs.VAR_INT, Entry::size,
                ByteBufCodecs.BOOL, Entry::open,
                ByteBufCodecs.BOOL, Entry::invited,
                Entry::new
        );
    }

    public static final Type<SquadSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "squad_sync"));

    public static final StreamCodec<ByteBuf, SquadSyncPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, SquadSyncPacket::enabled,
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), SquadSyncPacket::squads,
            ByteBufCodecs.VAR_INT, SquadSyncPacket::mySquadId,
            ByteBufCodecs.BOOL, SquadSyncPacket::amLeader,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), SquadSyncPacket::members,
            SquadSyncPacket::new
    );

    public static SquadSyncPacket disabled() {
        return new SquadSyncPacket(false, List.of(), -1, false, List.of());
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
