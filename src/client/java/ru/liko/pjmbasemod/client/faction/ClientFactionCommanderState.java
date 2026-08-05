package ru.liko.pjmbasemod.client.faction;

import ru.liko.pjmbasemod.common.network.packet.FactionCommanderSyncPacket;

import java.util.List;

public final class ClientFactionCommanderState {

    private static State state = State.empty();

    private ClientFactionCommanderState() {
    }

    public static void update(FactionCommanderSyncPacket packet) {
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
                packet.voteSecondsLeft()
        );
    }

    public static void reset() {
        state = State.empty();
    }

    public static State state() {
        return state;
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
            int voteSecondsLeft
    ) {
        public static State empty() {
            return new State(false, false, "", "", 0xF0B43A, "КМД", "КОМАНДИР ФРАКЦИИ",
                    "", List.of(), 0);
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
