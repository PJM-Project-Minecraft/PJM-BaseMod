package ru.liko.pjmbasemod.common.faction;

import org.junit.jupiter.api.Test;
import ru.liko.pjmbasemod.common.role.CombatRole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactionSelectionRulesTest {

    @Test
    void записьОСтаромВыбореНеЗаменяетЖивуюФракцию() {
        assertTrue(FactionSelectionRules.needsFirstJoinSelection(false));
    }

    @Test
    void игрокВБоевойФракцииНеНуждаетсяВПервичномВыборе() {
        assertFalse(FactionSelectionRules.needsFirstJoinSelection(true));
    }

    @Test
    void экранФракцииВсегдаНазначаетРольПоУмолчанию() {
        assertEquals(CombatRole.DEFAULT, FactionSelectionRules.initialRole());
    }

    @Test
    void приВыключенномМатчеБоецНеОстаетсяВЛобби() {
        assertTrue(FactionSelectionRules.shouldReturnFromLobby(false, true));
        assertFalse(FactionSelectionRules.shouldReturnFromLobby(true, true));
        assertFalse(FactionSelectionRules.shouldReturnFromLobby(false, false));
    }
}
