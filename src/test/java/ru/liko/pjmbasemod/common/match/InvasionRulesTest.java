package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Условия победы асимметричного штурма: таймаут держит оборона, все точки — атака. */
class InvasionRulesTest {

    @Test
    void attackerWinsOnlyWithEveryPoint() {
        assertNull(MatchRules.invasionWinner(2, 3, false, "usa", "ussr"));
        assertEquals("usa", MatchRules.invasionWinner(3, 3, false, "usa", "ussr"));
    }

    @Test
    void timeoutGivesTheRoundToDefence() {
        assertEquals("ussr", MatchRules.invasionWinner(2, 3, true, "usa", "ussr"));
    }

    @Test
    void takingEverythingBeatsTheClock() {
        // Оба условия сразу: штурм успел взять последнюю точку в тот же тик, что истёк таймер.
        assertEquals("usa", MatchRules.invasionWinner(3, 3, true, "usa", "ussr"));
    }

    @Test
    void mapWithoutCapturablePointsNeverHandsTheWinToAttacker() {
        // Разметка без отбираемых точек: иначе «0 >= 0» отдавало бы штурму победу на первом тике.
        assertNull(MatchRules.invasionWinner(0, 0, false, "usa", "ussr"));
        assertEquals("ussr", MatchRules.invasionWinner(0, 0, true, "usa", "ussr"));
    }

    @Test
    void modeDefaultsToAas() {
        assertEquals(MatchMode.AAS, MatchMode.byName(null));
        assertEquals(MatchMode.AAS, MatchMode.byName("что-то не то"));
        assertEquals(MatchMode.INVASION, MatchMode.byName("Invasion"));
    }
}
