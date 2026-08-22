package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraumaHudVisibilityTest {

    @Test
    void downedPlayerNeverSeesEitherHealthHud() {
        assertFalse(TraumaHudVisibility.showVanillaPlayerHealth(true, true));
        assertFalse(TraumaHudVisibility.showTraumaHealthBar(false, true));
    }

    @Test
    void downedRagdollDoesNotExposeItsMountHearts() {
        assertTrue(TraumaHudVisibility.hideVehicleHealth(true));
        assertFalse(TraumaHudVisibility.hideVehicleHealth(false));
    }

    @Test
    void regularPlayerKeepsConfiguredHealthHud() {
        assertTrue(TraumaHudVisibility.showVanillaPlayerHealth(true, false));
        assertFalse(TraumaHudVisibility.showVanillaPlayerHealth(false, false));
        assertTrue(TraumaHudVisibility.showTraumaHealthBar(false, false));
        assertFalse(TraumaHudVisibility.showTraumaHealthBar(true, false));
    }
}
