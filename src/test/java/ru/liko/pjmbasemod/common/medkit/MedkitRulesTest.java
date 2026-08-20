package ru.liko.pjmbasemod.common.medkit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MedkitRulesTest {

    @Test
    void onlyMedicRoleCanOperateMedkit() {
        assertTrue(MedkitRules.isMedic("medic"));
        assertFalse(MedkitRules.isMedic("assault"));
        assertFalse(MedkitRules.isMedic(null));
    }

    @Test
    void treatmentRequiresWoundedLivingAllyWhoIsNotDowned() {
        assertTrue(MedkitRules.canTreat(true, true, true, false, 12.0F, 20.0F));
        assertFalse(MedkitRules.canTreat(false, true, true, false, 12.0F, 20.0F));
        assertFalse(MedkitRules.canTreat(true, false, true, false, 12.0F, 20.0F));
        assertFalse(MedkitRules.canTreat(true, true, false, false, 12.0F, 20.0F));
        assertFalse(MedkitRules.canTreat(true, true, true, true, 12.0F, 20.0F));
        assertFalse(MedkitRules.canTreat(true, true, true, false, 20.0F, 20.0F));
    }

    @Test
    void exactNonEmptyFactionIsRequired() {
        assertTrue(MedkitRules.sameTeam("blue", "blue"));
        assertFalse(MedkitRules.sameTeam("blue", "red"));
        assertFalse(MedkitRules.sameTeam("", ""));
        assertFalse(MedkitRules.sameTeam(null, "blue"));
    }

    @Test
    void finalPulseNeverOverheals() {
        assertEquals(1.0F, MedkitRules.pulseAmount(10.0F, 20.0F));
        assertEquals(0.25F, MedkitRules.pulseAmount(19.75F, 20.0F));
        assertEquals(0.0F, MedkitRules.pulseAmount(20.0F, 20.0F));
    }

    @Test
    void allyUseExpiresAfterMissingKeepalive() {
        long last = 100L;
        assertFalse(MedkitRules.keepaliveExpired(last,
                last + MedkitRules.KEEPALIVE_TIMEOUT_TICKS));
        assertTrue(MedkitRules.keepaliveExpired(last,
                last + MedkitRules.KEEPALIVE_TIMEOUT_TICKS + 1));
        assertTrue(MedkitRules.keepaliveExpired(last, last - 1));
    }
}
