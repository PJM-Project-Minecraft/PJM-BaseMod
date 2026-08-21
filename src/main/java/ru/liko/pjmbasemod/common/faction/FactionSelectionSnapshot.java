package ru.liko.pjmbasemod.common.faction;

import net.minecraft.network.FriendlyByteBuf;
import ru.liko.pjmbasemod.common.network.packet.SquadSyncPacket;

import java.util.ArrayList;
import java.util.List;

public record FactionSelectionSnapshot(
        List<TeamEntry> teams,
        String currentTeam,
        boolean required
) {

    /**
     * {@code locked} — фракция «по приглашению», а у зрителя приглашения нет;
     * {@code eliminated} — фракция выбыла из текущего раунда; {@code balanceBlocked} — её нельзя
     * увеличить по автобалансу. Все три состояния закрывают выбор одинаково (серая строка
     * с замком), но с разной подписью. {@code playerCount} показывает текущий онлайн стороны.
     */
    public record TeamEntry(String id, String displayName, int color, boolean locked,
                            boolean eliminated, boolean balanceBlocked, int playerCount,
                            List<SquadSyncPacket.Entry> squads) {
        /** Выбрать нельзя по любой причине — единственная проверка для всей логики экрана. */
        public boolean unavailable() {
            return locked || eliminated || balanceBlocked;
        }
    }

    public static void write(FriendlyByteBuf buf, FactionSelectionSnapshot snapshot) {
        buf.writeUtf(snapshot.currentTeam());
        buf.writeBoolean(snapshot.required());
        buf.writeVarInt(snapshot.teams().size());
        for (TeamEntry team : snapshot.teams()) {
            buf.writeUtf(team.id());
            buf.writeUtf(team.displayName());
            buf.writeVarInt(team.color());
            buf.writeBoolean(team.locked());
            buf.writeBoolean(team.eliminated());
            buf.writeBoolean(team.balanceBlocked());
            buf.writeVarInt(team.playerCount());
            // Отряды фракции нужны второму шагу экрана: на нём игрок ещё не в команде,
            // и обычный SquadSyncPacket отрядов выбранной фракции ему не покажет.
            buf.writeVarInt(team.squads().size());
            for (SquadSyncPacket.Entry squad : team.squads()) {
                SquadSyncPacket.writeEntry(buf, squad);
            }
        }
    }

    public static FactionSelectionSnapshot read(FriendlyByteBuf buf) {
        String currentTeam = buf.readUtf();
        boolean required = buf.readBoolean();
        int teamCount = buf.readVarInt();
        List<TeamEntry> teams = new ArrayList<>(teamCount);
        for (int i = 0; i < teamCount; i++) {
            String id = buf.readUtf();
            String displayName = buf.readUtf();
            int color = buf.readVarInt();
            boolean locked = buf.readBoolean();
            boolean eliminated = buf.readBoolean();
            boolean balanceBlocked = buf.readBoolean();
            int playerCount = buf.readVarInt();
            int squadCount = buf.readVarInt();
            List<SquadSyncPacket.Entry> squads = new ArrayList<>(squadCount);
            for (int j = 0; j < squadCount; j++) {
                squads.add(SquadSyncPacket.readEntry(buf));
            }
            teams.add(new TeamEntry(id, displayName, color, locked, eliminated,
                    balanceBlocked, playerCount, List.copyOf(squads)));
        }
        return new FactionSelectionSnapshot(List.copyOf(teams), currentTeam, required);
    }
}
