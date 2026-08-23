package ru.liko.pjmbasemod.common.antigrief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemPickupPolicyTest {

    @Test
    void запрещаетПодниматьПредметыВВыживании() {
        assertTrue(ItemPickupPolicy.shouldCancel(true));
    }

    @Test
    void неЗапрещаетПодниматьПредметыВОстальныхРежимах() {
        assertFalse(ItemPickupPolicy.shouldCancel(false));
    }
}
