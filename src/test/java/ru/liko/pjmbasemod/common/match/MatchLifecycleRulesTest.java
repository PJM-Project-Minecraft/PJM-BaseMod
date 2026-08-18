package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchLifecycleRulesTest {

    @Test
    void resultsScreenWinsEvenBeforeResultsPhaseSyncArrives() {
        assertTrue(MatchLifecycleRules.suppressDeathScreen("BATTLE", true));
    }

    @Test
    void resultsPhaseBlocksLateDeathAfterResultsScreenWasClosed() {
        assertTrue(MatchLifecycleRules.suppressDeathScreen("RESULTS", false));
    }

    @Test
    void battleDeathStillOpensDeathScreen() {
        assertFalse(MatchLifecycleRules.suppressDeathScreen("BATTLE", false));
    }

    @Test
    void onlyDeadPlayersInResultsNeedAutomaticRecovery() {
        assertTrue(MatchLifecycleRules.needsRecovery(MatchPhase.RESULTS, true));
        assertFalse(MatchLifecycleRules.needsRecovery(MatchPhase.RESULTS, false));
        assertFalse(MatchLifecycleRules.needsRecovery(MatchPhase.BATTLE, true));
    }

    @Test
    void lateJoinerNeedsBaseSpawnOnlyWhileRoundIsActive() {
        assertTrue(MatchLifecycleRules.needsBaseSpawnAfterLogin(MatchPhase.STAGING));
        assertTrue(MatchLifecycleRules.needsBaseSpawnAfterLogin(MatchPhase.BATTLE));
        assertFalse(MatchLifecycleRules.needsBaseSpawnAfterLogin(MatchPhase.LOBBY));
        assertFalse(MatchLifecycleRules.needsBaseSpawnAfterLogin(MatchPhase.RESULTS));
    }

    @Test
    void advancingLastResultsPageClosesScreenEvenWhenVotingIsShown() {
        assertEquals(-1, MatchLifecycleRules.nextResultsPage(3, 4));
    }
}
