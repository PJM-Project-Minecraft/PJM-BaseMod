package ru.liko.pjmbasemod.common.knockdown;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.ReviveItem.BANDAGE;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.ReviveItem.MEDKIT;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.ReviveItem.NONE;
import static ru.liko.pjmbasemod.common.knockdown.KnockdownRules.ReviveItem.TOURNIQUET;

class KnockdownReviveItemsTest {

    @Test
    void бинтПоднимаетДляЛюбойРолиААптечкаТолькоДляМедика() {
        assertTrue(KnockdownRules.canReviveWith(BANDAGE, false));
        assertTrue(KnockdownRules.canReviveWith(BANDAGE, true));
        assertFalse(KnockdownRules.canReviveWith(MEDKIT, false));
        assertTrue(KnockdownRules.canReviveWith(MEDKIT, true));
        assertFalse(KnockdownRules.canReviveWith(TOURNIQUET, true));
        assertFalse(KnockdownRules.canReviveWith(NONE, true));
    }

    @Test
    void успешноеПоднятиеРасходуетТолькоБинтНеВКреативе() {
        assertEquals(1, KnockdownRules.remainingReviveItemCount(BANDAGE, 2, false));
        assertEquals(2, KnockdownRules.remainingReviveItemCount(BANDAGE, 2, true));
        assertEquals(1, KnockdownRules.remainingReviveItemCount(MEDKIT, 1, false));
    }
}
