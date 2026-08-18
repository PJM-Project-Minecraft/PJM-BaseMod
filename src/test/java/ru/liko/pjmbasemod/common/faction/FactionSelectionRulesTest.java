package ru.liko.pjmbasemod.common.faction;

import org.junit.jupiter.api.Test;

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
}
