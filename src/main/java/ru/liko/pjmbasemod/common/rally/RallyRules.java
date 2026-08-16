package ru.liko.pjmbasemod.common.rally;

/**
 * Чистые правила ралли — без единого импорта Minecraft, чтобы покрываться юнит-тестами.
 * Вся арифметика точки живёт здесь; {@code RallyManager} только подставляет данные мира.
 */
public final class RallyRules {

    private RallyRules() {}

    /**
     * Накопление присутствия врага у точки, шаг — одна секунда.
     * Счётчик именно непрерывный: тик без врага обнуляет его, иначе ралли снёс бы
     * любой проход мимо, растянутый на всю битву.
     */
    public static int accumulateEnemySeconds(int current, boolean enemyPresent) {
        return enemyPresent ? current + 1 : 0;
    }

    /** Снесено ли ралли простоявшим рядом врагом. {@code destroySeconds <= 0} — механика выключена. */
    public static boolean destroyedByEnemy(int enemySeconds, int destroySeconds) {
        return destroySeconds > 0 && enemySeconds >= destroySeconds;
    }

    /** Ближе ли две точки, чем разрешено. Расстояние плоское, по X/Z. */
    public static boolean tooClose(int x1, int z1, int x2, int z2, int minDistance) {
        if (minDistance <= 0) return false;
        long dx = (long) x1 - x2;
        long dz = (long) z1 - z2;
        return dx * dx + dz * dz < (long) minDistance * minDistance;
    }

    /** Можно ли возродиться на точке прямо сейчас. */
    public static boolean available(int remainingSpawns, int cooldownSecondsLeft, boolean enemyNearby) {
        return remainingSpawns > 0 && cooldownSecondsLeft <= 0 && !enemyNearby;
    }

    /** Управлять точкой может только лидер существующего отряда при включённой подсистеме. */
    public static boolean canManage(boolean enabled, boolean hasTeam, boolean inSquad, boolean leader) {
        return enabled && hasTeam && inSquad && leader;
    }

    /** Продлить точку можно только до того, как будет потрачен её последний респавн. */
    public static boolean canRenew(int remainingSpawns) {
        return remainingSpawns == 1;
    }

}
