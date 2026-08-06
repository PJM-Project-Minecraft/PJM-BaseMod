package ru.liko.pjmbasemod.client.faction;

import ru.liko.pjmbasemod.common.network.packet.FactionCommanderSyncPacket;

import java.util.List;

public final class ClientFactionCommanderState {

    private static State state = State.empty();
    /** Момент приёма последнего синка — по нему кулдаун истекает сам, без новых пакетов. */
    private static long updatedAt;

    private ClientFactionCommanderState() {
    }

    public static void update(FactionCommanderSyncPacket packet) {
        updatedAt = System.currentTimeMillis();
        state = new State(
                packet.active(),
                packet.canCommand(),
                packet.teamId(),
                packet.teamName(),
                packet.teamColor(),
                packet.roleShortName(),
                packet.roleDisplayName(),
                packet.commanderName(),
                packet.candidates(),
                packet.voteSecondsLeft(),
                packet.reapplyCooldownMinutes()
        );
    }

    public static void reset() {
        state = State.empty();
        updatedAt = 0L;
    }

    public static State state() {
        return state;
    }

    /**
     * Остаток кулдауна переизбрания в минутах с поправкой на время, прошедшее с последнего
     * синка: сервер шлёт его редко, и без поправки погашенная кнопка так и висела бы
     * погашенной после истечения срока.
     */
    public static int reapplyCooldownMinutes() {
        int minutes = state.reapplyCooldownMinutes();
        if (minutes <= 0) return 0;
        long remaining = minutes * 60_000L - (System.currentTimeMillis() - updatedAt);
        return remaining <= 0 ? 0 : (int) ((remaining + 59_999L) / 60_000L);
    }

    public record State(
            boolean active,
            boolean canCommand,
            String teamId,
            String teamName,
            int teamColor,
            String roleShortName,
            String roleDisplayName,
            String commanderName,
            List<String> candidates,
            int voteSecondsLeft,
            int reapplyCooldownMinutes
    ) {
        public static State empty() {
            return new State(false, false, "", "", 0xF0B43A, "КМД", "КОМАНДИР ФРАКЦИИ",
                    "", List.of(), 0, 0);
        }

        /** У фракции есть действующий командир. */
        public boolean hasCommander() {
            return !commanderName.isBlank();
        }

        /** Идут выборы: окно открыто и в нём есть кандидаты. */
        public boolean electionRunning() {
            return !candidates.isEmpty();
        }
    }
}
