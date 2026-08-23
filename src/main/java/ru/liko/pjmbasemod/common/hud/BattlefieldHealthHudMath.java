package ru.liko.pjmbasemod.common.hud;

/**
 * Чистая математика компактного Battlefield-style HUD здоровья.
 * Методы работают только с примитивами и не выделяют объекты в render-loop.
 */
public final class BattlefieldHealthHudMath {
    public static final int NORMAL_HEALTH_COLOR = 0xFFE9EDF0;
    public static final int CRITICAL_HEALTH_COLOR = 0xFFE5483F;
    public static final float CRITICAL_HEALTH_RATIO = 0.30F;

    private static final int SAFE_LEFT_MARGIN = 8;
    private static final int VANILLA_HOTBAR_HEIGHT = 22;
    private static final int GAP_ABOVE_HOTBAR = 4;

    private BattlefieldHealthHudMath() {
    }

    public static int healthColor(float healthRatio) {
        return healthRatio <= CRITICAL_HEALTH_RATIO
                ? CRITICAL_HEALTH_COLOR
                : NORMAL_HEALTH_COLOR;
    }

    public static int panelX(int screenWidth, int panelWidth) {
        return Math.max(0, Math.min(SAFE_LEFT_MARGIN, screenWidth - panelWidth));
    }

    public static int panelY(int screenHeight, int panelHeight) {
        return screenHeight - VANILLA_HOTBAR_HEIGHT - GAP_ABOVE_HOTBAR - panelHeight;
    }

    /** Одинаковый отступ обеих половин перекладины от центра нечётного креста. */
    public static int crossArmOffset(int size, int thickness) {
        return Math.max(0, (size - thickness) / 2);
    }
}
