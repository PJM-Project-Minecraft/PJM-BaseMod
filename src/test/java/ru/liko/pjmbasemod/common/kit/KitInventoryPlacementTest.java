package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KitInventoryPlacementTest {

    @Test
    void ammoStartsAfterHotbar() {
        assertEquals(9, KitInventoryPlacement.firstSlot(true));
    }

    @Test
    void regularItemsMayUseHotbar() {
        assertEquals(0, KitInventoryPlacement.firstSlot(false));
    }
}
