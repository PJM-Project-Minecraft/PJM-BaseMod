package ru.liko.pjmbasemod.common.match;

/** Порядок действий при входе в RESULTS: экран итогов нельзя слать раньше смены измерения. */
public final class MatchResultsSequence {

    private MatchResultsSequence() {}

    public static void enter(Runnable stabilizePlayers, Runnable clearInventories, Runnable clearRoles,
                             Runnable teleportToLobby, Runnable clearRallies,
                             Runnable clearEntities, Runnable syncResults) {
        stabilizePlayers.run();
        clearInventories.run();
        clearRoles.run();
        teleportToLobby.run();
        clearRallies.run();
        clearEntities.run();
        syncResults.run();
    }
}
