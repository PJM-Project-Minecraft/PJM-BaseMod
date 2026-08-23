package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BattlefieldHealthHudMathTest {

    @Test
    void primaryBarIsWhiteNormallyAndRedOnlyInCriticalState() {
        assertEquals(0xFFE9EDF0, BattlefieldHealthHudMath.healthColor(1.0F));
        assertEquals(0xFFE9EDF0, BattlefieldHealthHudMath.healthColor(0.31F));
        assertEquals(0xFFE5483F, BattlefieldHealthHudMath.healthColor(0.30F));
        assertEquals(0xFFE5483F, BattlefieldHealthHudMath.healthColor(0.0F));
    }

    @Test
    void compactPanelUsesEqualLeftAndBottomScreenMargins() {
        int screenWidth = 320;
        int screenHeight = 180;
        int panelWidth = 120;
        int panelHeight = 28;

        int x = BattlefieldHealthHudMath.panelX(screenWidth, panelWidth);
        int y = BattlefieldHealthHudMath.panelY(screenHeight, panelHeight);

        assertEquals(8, x);
        assertEquals(144, y);
        assertEquals(x, screenHeight - (y + panelHeight));
    }

    @Test
    void leftAnchorStaysInsideVeryNarrowGui() {
        assertEquals(4, BattlefieldHealthHudMath.panelX(124, 120));
        assertEquals(0, BattlefieldHealthHudMath.panelX(100, 120));
    }

    @Test
    void bottomAnchorStaysInsideVeryShortGui() {
        assertEquals(0, BattlefieldHealthHudMath.panelY(32, 28));
        assertEquals(0, BattlefieldHealthHudMath.panelY(20, 28));
    }

    @Test
    void oddMedicalCrossKeepsEqualArmsAroundItsCenter() {
        int offset = BattlefieldHealthHudMath.crossArmOffset(17, 5);

        assertEquals(6, offset);
        assertEquals(17, offset + 5 + offset);
    }
}
