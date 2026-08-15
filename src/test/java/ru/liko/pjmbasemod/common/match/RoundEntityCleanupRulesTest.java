package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundEntityCleanupRulesTest {

    @Test
    void удаляетЛюбуюНеигровуюСущностьСПоляБоя() {
        assertTrue(RoundEntityCleanupRules.shouldRemove(false, false));
    }

    @Test
    void сохраняетИгроковИЛобби() {
        assertFalse(RoundEntityCleanupRules.shouldRemove(false, true));
        assertFalse(RoundEntityCleanupRules.shouldRemove(true, false));
        assertFalse(RoundEntityCleanupRules.shouldRemove(true, true));
    }
}
