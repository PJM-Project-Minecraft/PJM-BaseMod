package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;
import ru.liko.pjmbasemod.trauma.Config;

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

    @Test
    void presentationModesKeepMinimalHudHiddenAndFullHudVisible() {
        assertFalse(TraumaHudVisibility.showTraumaHealthBar(false, false,
                Config.HudPresentation.MINIMAL, Config.MedicalDifficulty.REFORGER,
                Config.GuiPosition.BOTTOM_LEFT));
        assertFalse(TraumaHudVisibility.showTraumaHealthBar(false, false,
                Config.HudPresentation.AUTO, Config.MedicalDifficulty.SQUAD,
                Config.GuiPosition.BOTTOM_LEFT));
        assertTrue(TraumaHudVisibility.showTraumaHealthBar(false, false,
                Config.HudPresentation.AUTO, Config.MedicalDifficulty.REFORGER,
                Config.GuiPosition.BOTTOM_LEFT));
        assertTrue(TraumaHudVisibility.showTraumaHealthBar(false, false,
                Config.HudPresentation.FULL, Config.MedicalDifficulty.SQUAD,
                Config.GuiPosition.BOTTOM_RIGHT));
    }

    @Test
    void disabledPositionStillSuppressesFullHud() {
        assertFalse(TraumaHudVisibility.showTraumaHealthBar(false, false,
                Config.HudPresentation.FULL, Config.MedicalDifficulty.REFORGER,
                Config.GuiPosition.DISABLED));
    }
}
