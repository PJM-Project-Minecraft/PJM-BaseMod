package ru.liko.pjmbasemod.common.network.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.List;
import java.util.UUID;

/**
 * S→C: состояние отрядов фракции игрока — всё, что рисует {@code SquadScreen}.
 *
 * <p>Кодек написан вручную: полей больше, чем принимает {@code StreamCodec.composite}.</p>
 *
 * @param maxSize   лимит состава отряда (для подписи «3/9»)
 * @param mySquadId id отряда игрока или -1, если он вне отряда
 * @param members   состав своего отряда (пусто, если вне отряда)
 * @param recruits  онлайн-сокомандники без отряда — кандидаты на приглашение
 */
public record SquadSyncPacket(boolean enabled, int maxSize, List<Entry> squads, int mySquadId,
                              boolean amLeader, List<Member> members,
                              List<Member> recruits) implements CustomPacketPayload {

    /**
     * @param name    имя, заданное лидером; пустое — отряд зовётся по позывному
     * @param invited есть ли у получателя действующее приглашение в этот отряд
     */
    public record Entry(int id, String callsign, String name, String leaderName,
                        int size, boolean open, boolean invited) {}

    /** Игрок в списке состава или кандидатов. */
    public record Member(UUID id, String name, boolean online, boolean leader) {}

    public static final Type<SquadSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "squad_sync"));

    public static final StreamCodec<ByteBuf, SquadSyncPacket> STREAM_CODEC =
            StreamCodec.of(SquadSyncPacket::write, SquadSyncPacket::read);

    public static SquadSyncPacket disabled() {
        return new SquadSyncPacket(false, 0, List.of(), -1, false, List.of(), List.of());
    }

    /** Игрок вне фракции: отрядов не видит, но подсистема включена. */
    public static SquadSyncPacket noTeam(int maxSize) {
        return new SquadSyncPacket(true, maxSize, List.of(), -1, false, List.of(), List.of());
    }

    /** Запись одного отряда. Публичная: тем же форматом отряды едут в снимке выбора фракции. */
    public static void writeEntry(ByteBuf buf, Entry entry) {
        ByteBufCodecs.VAR_INT.encode(buf, entry.id());
        ByteBufCodecs.STRING_UTF8.encode(buf, entry.callsign());
        ByteBufCodecs.STRING_UTF8.encode(buf, entry.name());
        ByteBufCodecs.STRING_UTF8.encode(buf, entry.leaderName());
        ByteBufCodecs.VAR_INT.encode(buf, entry.size());
        buf.writeBoolean(entry.open());
        buf.writeBoolean(entry.invited());
    }

    public static Entry readEntry(ByteBuf buf) {
        return new Entry(
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.STRING_UTF8.decode(buf),
                ByteBufCodecs.STRING_UTF8.decode(buf),
                ByteBufCodecs.STRING_UTF8.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                buf.readBoolean(),
                buf.readBoolean());
    }

    private static void write(ByteBuf buf, SquadSyncPacket packet) {
        buf.writeBoolean(packet.enabled);
        ByteBufCodecs.VAR_INT.encode(buf, packet.maxSize);
        ByteBufCodecs.VAR_INT.encode(buf, packet.squads.size());
        for (Entry entry : packet.squads) {
            writeEntry(buf, entry);
        }
        ByteBufCodecs.VAR_INT.encode(buf, packet.mySquadId);
        buf.writeBoolean(packet.amLeader);
        writeMembers(buf, packet.members);
        writeMembers(buf, packet.recruits);
    }

    private static SquadSyncPacket read(ByteBuf buf) {
        boolean enabled = buf.readBoolean();
        int maxSize = ByteBufCodecs.VAR_INT.decode(buf);
        int count = ByteBufCodecs.VAR_INT.decode(buf);
        List<Entry> squads = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            squads.add(readEntry(buf));
        }
        int mySquadId = ByteBufCodecs.VAR_INT.decode(buf);
        boolean amLeader = buf.readBoolean();
        return new SquadSyncPacket(enabled, maxSize, squads, mySquadId, amLeader,
                readMembers(buf), readMembers(buf));
    }

    private static void writeMembers(ByteBuf buf, List<Member> members) {
        ByteBufCodecs.VAR_INT.encode(buf, members.size());
        for (Member member : members) {
            UUIDUtil.STREAM_CODEC.encode(buf, member.id());
            ByteBufCodecs.STRING_UTF8.encode(buf, member.name());
            buf.writeBoolean(member.online());
            buf.writeBoolean(member.leader());
        }
    }

    private static List<Member> readMembers(ByteBuf buf) {
        int count = ByteBufCodecs.VAR_INT.decode(buf);
        List<Member> members = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            members.add(new Member(
                    UUIDUtil.STREAM_CODEC.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    buf.readBoolean(),
                    buf.readBoolean()));
        }
        return members;
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
