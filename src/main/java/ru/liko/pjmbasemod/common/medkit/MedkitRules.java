package ru.liko.pjmbasemod.common.medkit;

/** Чистые правила лечения аптечкой медика в стиле Squad. */
public final class MedkitRules {

    /** Один импульс раз в полсекунды: 2 HP (одно сердце) в секунду. */
    public static final int HEAL_PULSE_TICKS = 10;
    public static final float HEAL_PER_PULSE = 1.0F;

    /** Клиент подтверждает удержание ЛКМ каждые 5 тиков; запас покрывает потерю одного пакета. */
    public static final long KEEPALIVE_TIMEOUT_TICKS = 12L;

    private MedkitRules() {}

    public static boolean isMedic(String roleId) {
        return "medic".equals(roleId);
    }

    public static boolean sameTeam(String healerTeam, String patientTeam) {
        return healerTeam != null && !healerTeam.isBlank() && healerTeam.equals(patientTeam);
    }

    public static boolean canTreat(boolean medic, boolean sameTeam, boolean alive,
                                   boolean downed, float health, float maxHealth) {
        return medic && sameTeam && alive && !downed && health + 1.0e-4F < maxHealth;
    }

    public static float pulseAmount(float health, float maxHealth) {
        return Math.max(0.0F, Math.min(HEAL_PER_PULSE, maxHealth - health));
    }

    public static boolean keepaliveExpired(long lastKeepaliveTick, long nowTick) {
        return nowTick < lastKeepaliveTick
                || nowTick - lastKeepaliveTick > KEEPALIVE_TIMEOUT_TICKS;
    }
}
