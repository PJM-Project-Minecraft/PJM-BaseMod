package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BattlefieldHealthHudMathTest {

    @Test
    void primaryBarIsWhiteNormallyAndRedOnlyInCriticalState() {
        assertEquals(0xFFE9EDF0, BattlefieldHealthHudMath.healthColor(1.0F));
        assertEquals(0xFFE9EDF0, BattlefieldHealthHudMath.healthColor(0.31F));
        assertEquals(0xFFE5483F, BattlefieldHealthHudMath.healthColor(0.30F));
        assertEquals(0xFFE5483F, BattlefieldHealthHudMath.healthColor(0.0F));
    }

    @Test
    void panelIsCenteredAndEntirelyAboveTheVanillaHotbar() {
        int screenWidth = 320;
        int screenHeight = 180;
        int panelWidth = 156;
        int panelHeight = 36;

        int x = BattlefieldHealthHudMath.panelX(screenWidth, panelWidth);
        int y = BattlefieldHealthHudMath.panelY(screenHeight, panelHeight);

        assertEquals(82, x);
        assertEquals(118, y);
        assertTrue(y + panelHeight <= screenHeight - 22 - 4);
    }

    @Test
    void oddMedicalCrossKeepsEqualArmsAroundItsCenter() {
        int offset = BattlefieldHealthHudMath.crossArmOffset(17, 5);

        assertEquals(6, offset);
        assertEquals(17, offset + 5 + offset);
    }
}
