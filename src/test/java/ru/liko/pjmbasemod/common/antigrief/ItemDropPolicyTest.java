package ru.liko.pjmbasemod.common.antigrief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemDropPolicyTest {

    @Test
    void запрещаетВыбрасыватьЛюбыеПредметыВВыживании() {
        assertTrue(ItemDropPolicy.shouldCancel(true, ItemDropPolicy.ItemKind.BLOCK));
        assertTrue(ItemDropPolicy.shouldCancel(true, ItemDropPolicy.ItemKind.OTHER));
    }

    @Test
    void неЗапрещаетВыбрасыватьПредметыВТворческомРежиме() {
        assertFalse(ItemDropPolicy.shouldCancel(false, ItemDropPolicy.ItemKind.BLOCK));
        assertFalse(ItemDropPolicy.shouldCancel(false, ItemDropPolicy.ItemKind.OTHER));
    }
}
