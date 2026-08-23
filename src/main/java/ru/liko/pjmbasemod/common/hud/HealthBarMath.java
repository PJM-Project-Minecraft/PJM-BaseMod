package ru.liko.pjmbasemod.common.hud;

/** Математика Battlefield-style полосы здоровья без клиентских зависимостей. */
public final class HealthBarMath {

    private HealthBarMath() {}

    public static float ratio(float health, float maxHealth) {
        if (maxHealth <= 0.0F) return 0.0F;
        return clamp01(health / maxHealth);
    }

    public static int filledSegments(float health, float maxHealth, int segments) {
        if (segments <= 0) return 0;
        return Math.round(ratio(health, maxHealth) * segments);
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
