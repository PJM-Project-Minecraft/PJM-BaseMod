package ru.liko.pjmbasemod.common.health;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HealingRulesTest {

    @Test
    void disableHungerAlsoDisablesAllPlayerHealing() {
        assertFalse(HealingRules.isHealingAllowed(true));
    }

    @Test
    void healingRemainsAllowedWhenHungerIsEnabled() {
        assertTrue(HealingRules.isHealingAllowed(false));
    }
}
