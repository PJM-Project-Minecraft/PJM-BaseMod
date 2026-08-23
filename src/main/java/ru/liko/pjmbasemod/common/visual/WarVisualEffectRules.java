package ru.liko.pjmbasemod.common.visual;

/** Выбирает единую post-цепочку без одновременной загрузки конфликтующих эффектов. */
public final class WarVisualEffectRules {
    private WarVisualEffectRules() {
    }

    public static Mode select(boolean warEnabled, boolean hitBlur, boolean lowHealth) {
        if (hitBlur) {
            return warEnabled ? Mode.WAR_HIT_BLUR : Mode.HIT_BLUR;
        }
        if (lowHealth) {
            return warEnabled ? Mode.WAR_LOW_HEALTH : Mode.LOW_HEALTH;
        }
        return warEnabled ? Mode.WAR_GRADE : Mode.NONE;
    }

    public enum Mode {
        NONE,
        HIT_BLUR,
        LOW_HEALTH,
        WAR_GRADE,
        WAR_HIT_BLUR,
        WAR_LOW_HEALTH
    }
}
