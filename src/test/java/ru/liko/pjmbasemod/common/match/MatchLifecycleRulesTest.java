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

    @Test
    void battleActionsStopExactlyAtTheDeadline() {
        assertTrue(MatchLifecycleRules.battleOpen(MatchPhase.BATTLE, 10_000L, 9_999L));
        assertFalse(MatchLifecycleRules.battleOpen(MatchPhase.BATTLE, 10_000L, 10_000L));
        assertFalse(MatchLifecycleRules.battleOpen(MatchPhase.STAGING, 10_000L, 9_999L));
    }

    @Test
    void onlyPlayingAndAliveFactionCanContestCaptureDuringMatch() {
        assertTrue(MatchLifecycleRules.canContestCapture(false, true, false));
        assertTrue(MatchLifecycleRules.canContestCapture(true, true, false));
        assertFalse(MatchLifecycleRules.canContestCapture(true, false, false));
        assertFalse(MatchLifecycleRules.canContestCapture(true, true, true));
    }
}
