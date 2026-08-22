package ru.liko.pjmbasemod.common.hud;

/**
 * Чистая математика Battlefield-style обратной связи о здоровье.
 *
 * <p>Класс не хранит client-state и не зависит от Minecraft: он только преобразует
 * HP и геометрию в нормализованные величины. Вся мутабельная анимация живёт в client source set.</p>
 */
public final class ImmersiveHealthEffectMath {

    private ImmersiveHealthEffectMath() {
    }

    /** Красная виньетка: ноль на 45% HP, полная на 10% HP. */
    public static float lowHealthVignette(float health, float maxHealth) {
        if (maxHealth <= 0f) return 0f;
        float ratio = clamp01(health / maxHealth);
        return smoothStep(clamp01((0.45f - ratio) / 0.35f));
    }

    /** Критическое давление по краям: от 25% до 5% HP. */
    public static float criticalPressure(float health, float maxHealth) {
        if (maxHealth <= 0f) return 0f;
        float ratio = clamp01(health / maxHealth);
        return smoothStep(clamp01((0.25f - ratio) / 0.20f));
    }

    /** Короткий импуль урона; лечение и нулевое изменение его не создают. */
    public static float damageImpulse(float previousHealth, float currentHealth, float maxHealth) {
        if (maxHealth <= 0f || previousHealth <= 0f || currentHealth >= previousHealth) return 0f;
        float damageRatio = (previousHealth - currentHealth) / maxHealth;
        return clamp01(0.28f + damageRatio * 2.4f);
    }

    /** Быстрая атака и медленный release без перелёта через цель. */
    public static float smoothTowards(float current, float target, float attack, float release) {
        float safeCurrent = clamp01(current);
        float safeTarget = clamp01(target);
        float factor = clamp01(safeTarget > safeCurrent ? attack : release);
        return clamp01(safeCurrent + (safeTarget - safeCurrent) * factor);
    }

    /** Период сердцебиения: 2.2 с на 30% HP, 0.9 с у самой смерти. */
    public static int heartbeatDelayTicks(float healthRatio) {
        float normalized = clamp01(healthRatio / 0.30f);
        return Math.round(18f + normalized * 26f);
    }

    /** Двойной визуальный толчок после звука сердца; 1 означает отсутствие усиления. */
    public static float heartbeatPulse(long elapsedMs) {
        if (elapsedMs < 0L || elapsedMs >= 370L) return 1f;
        float firstBeat = elapsedMs < 150L ? 1f - elapsedMs / 150f : 0f;
        float secondBeat = elapsedMs >= 170L ? (1f - (elapsedMs - 170L) / 200f) * 0.65f : 0f;
        return 1f + Math.max(firstBeat, Math.max(0f, secondBeat)) * 0.28f;
    }

    /**
     * Угол атакующего относительно взгляда: 0 — перед игроком, +90 — справа,
     * -90 — слева, +/-180 — сзади.
     */
    public static float relativeDamageAngleDegrees(float viewYaw, double playerX, double playerZ,
                                                    double sourceX, double sourceZ) {
        double dx = sourceX - playerX;
        double dz = sourceZ - playerZ;
        if (dx * dx + dz * dz < 1.0e-8d) return 0f;
        float sourceYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        return wrapDegrees(sourceYaw - viewYaw);
    }

    private static float smoothStep(float value) {
        float x = clamp01(value);
        return x * x * (3f - 2f * x);
    }

    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped >= 180f) wrapped -= 360f;
        if (wrapped < -180f) wrapped += 360f;
        return wrapped;
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
