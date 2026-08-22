package ru.liko.pjmbasemod.common.visual;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WarVisualEffectRulesTest {
    @Test
    void selectsNoEffectWhenEverythingIsDisabled() {
        assertEquals(WarVisualEffectRules.Mode.NONE,
                WarVisualEffectRules.select(false, false, false));
    }

    @Test
    void preservesExistingTraumaEffectsWithoutWarGrade() {
        assertEquals(WarVisualEffectRules.Mode.HIT_BLUR,
                WarVisualEffectRules.select(false, true, false));
        assertEquals(WarVisualEffectRules.Mode.LOW_HEALTH,
                WarVisualEffectRules.select(false, false, true));
        assertEquals(WarVisualEffectRules.Mode.HIT_BLUR,
                WarVisualEffectRules.select(false, true, true));
    }

    @Test
    void combinesWarGradeWithEveryTraumaMode() {
        assertEquals(WarVisualEffectRules.Mode.WAR_GRADE,
                WarVisualEffectRules.select(true, false, false));
        assertEquals(WarVisualEffectRules.Mode.WAR_HIT_BLUR,
                WarVisualEffectRules.select(true, true, false));
        assertEquals(WarVisualEffectRules.Mode.WAR_LOW_HEALTH,
                WarVisualEffectRules.select(true, false, true));
        assertEquals(WarVisualEffectRules.Mode.WAR_HIT_BLUR,
                WarVisualEffectRules.select(true, true, true));
    }
}
