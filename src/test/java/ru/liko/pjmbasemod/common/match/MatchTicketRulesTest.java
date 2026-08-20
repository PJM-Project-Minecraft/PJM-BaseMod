package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchTicketRulesTest {

    @Test
    void нольВПодготовкеНеВыбрасываетФракциюДоБоя() {
        MatchTicketRules.Change change = MatchTicketRules.spend(
                MatchPhase.STAGING, 5, 10, false);

        assertTrue(change.changed());
        assertEquals(0, change.balance());
        assertFalse(change.eliminate());
    }

    @Test
    void нольВБоюТребуетЕдинственногоПереходаВВыбывание() {
        MatchTicketRules.Change change = MatchTicketRules.spend(
                MatchPhase.BATTLE, 5, 10, false);

        assertTrue(change.eliminate());
        assertFalse(MatchTicketRules.spend(MatchPhase.BATTLE, 0, 1, true).changed());
    }

    @Test
    void внеЖивыхФазБалансНеМеняется() {
        assertFalse(MatchTicketRules.spend(MatchPhase.LOBBY, 100, 1, false).changed());
        assertFalse(MatchTicketRules.refund(MatchPhase.RESULTS, 10, 5, false).changed());
    }

    @Test
    void нулевойБалансВыбываетТочноНаВходеВБой() {
        assertTrue(MatchTicketRules.eliminateOnBattleStart(0, false));
        assertFalse(MatchTicketRules.eliminateOnBattleStart(1, false));
        assertFalse(MatchTicketRules.eliminateOnBattleStart(0, true));
    }
}
