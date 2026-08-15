package ru.liko.pjmbasemod.common.match;

/** Порядок действий при входе в RESULTS: экран итогов нельзя слать раньше смены измерения. */
public final class MatchResultsSequence {

    private MatchResultsSequence() {}

    public static void enter(Runnable stabilizePlayers, Runnable teleportToLobby,
                             Runnable clearEntities, Runnable syncResults) {
        stabilizePlayers.run();
        teleportToLobby.run();
        clearEntities.run();
        syncResults.run();
    }
}
