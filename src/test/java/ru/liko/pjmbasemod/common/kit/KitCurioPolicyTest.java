package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitCurioPolicyTest {

    @Test
    void roleChangeKeepsOccupiedCurioInsteadOfReplacingIt() {
        assertTrue(KitCurioPolicy.shouldKeepExisting(true, false, true));
    }

    @Test
    void roleChangeCanEquipIntoEmptyCurioSlot() {
        assertFalse(KitCurioPolicy.shouldKeepExisting(true, false, false));
    }

    @Test
    void ordinaryMenuApplyStillReplacesDifferentCurio() {
        assertFalse(KitCurioPolicy.shouldKeepExisting(false, false, true));
    }

    @Test
    void alreadyEquippedSelectionIsAlwaysKept() {
        assertTrue(KitCurioPolicy.shouldKeepExisting(false, true, true));
    }
}
