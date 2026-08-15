package ru.liko.pjmbasemod.common.antigrief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockChangePolicyTest {

    @Test
    void журналВосстановленияНеОтключаетAntigrief() {
        assertTrue(BlockChangePolicy.shouldCancel(true, false));
    }

    @Test
    void разрешённыйAntigriefБлокНеОтменяется() {
        assertFalse(BlockChangePolicy.shouldCancel(true, true));
        assertFalse(BlockChangePolicy.shouldCancel(false, true));
    }
}
