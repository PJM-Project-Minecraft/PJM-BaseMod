package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundEntityCleanupRulesTest {

    @Test
    void удаляетТолькоПостороннююНеигровуюСущностьСПоляБоя() {
        assertTrue(RoundEntityCleanupRules.shouldRemove(false, false, false, false));
    }

    @Test
    void сохраняетИгроковЛоббиИСущностиPjm() {
        assertFalse(RoundEntityCleanupRules.shouldRemove(false, true, false, false));
        assertFalse(RoundEntityCleanupRules.shouldRemove(true, false, false, false));
        assertFalse(RoundEntityCleanupRules.shouldRemove(false, false, true, false));
    }

    @Test
    void сохраняетТехникуГаражаДажеЕслиЕёТипПринадлежитДругомуМоду() {
        assertFalse(RoundEntityCleanupRules.shouldRemove(false, false, false, true));
    }
}
