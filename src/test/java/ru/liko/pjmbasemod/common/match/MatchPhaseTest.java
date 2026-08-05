package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Цикл фаз раунда: LOBBY → STAGING → BATTLE → RESULTS → LOBBY. */
class MatchPhaseTest {

    @Test
    void nextWalksTheCycle() {
        assertEquals(MatchPhase.STAGING, MatchPhase.LOBBY.next());
        assertEquals(MatchPhase.BATTLE, MatchPhase.STAGING.next());
        assertEquals(MatchPhase.RESULTS, MatchPhase.BATTLE.next());
    }

    @Test
    void cycleWrapsBackToLobby() {
        assertEquals(MatchPhase.LOBBY, MatchPhase.RESULTS.next());
    }

    @Test
    void byNameIsCaseInsensitive() {
        assertEquals(MatchPhase.BATTLE, MatchPhase.byName("battle"));
        assertEquals(MatchPhase.BATTLE, MatchPhase.byName("BATTLE"));
        assertEquals(MatchPhase.RESULTS, MatchPhase.byName("Results"));
    }

    @Test
    void byNameFallsBackToLobbyOnGarbage() {
        assertEquals(MatchPhase.LOBBY, MatchPhase.byName(""));
        assertEquals(MatchPhase.LOBBY, MatchPhase.byName("nonsense"));
        assertEquals(MatchPhase.LOBBY, MatchPhase.byName(null));
    }
}
