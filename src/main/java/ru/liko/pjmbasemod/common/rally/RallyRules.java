package ru.liko.pjmbasemod.common.rally;

/**
 * Чистые правила ралли — без единого импорта Minecraft, чтобы покрываться юнит-тестами.
 * Вся арифметика точки живёт здесь; {@code RallyManager} только подставляет данные мира.
 */
public final class RallyRules {

    private RallyRules() {}

    /** Ближе ли две точки, чем разрешено. Расстояние плоское, по X/Z. */
    public static boolean tooClose(int x1, int z1, int x2, int z2, int minDistance) {
        if (minDistance <= 0) return false;
        long dx = (long) x1 - x2;
        long dz = (long) z1 - z2;
        return dx * dx + dz * dz < (long) minDistance * minDistance;
    }

    /** Можно ли возродиться на точке прямо сейчас. Лимита на число возрождений нет. */
    public static boolean available(int cooldownSecondsLeft, boolean enemyNearby) {
        return available(cooldownSecondsLeft, enemyNearby, false);
    }

    /** Активный вражеский подрыв блокирует ралли сразу, не дожидаясь взрыва. */
    public static boolean available(int cooldownSecondsLeft, boolean enemyNearby,
                                    boolean sabotageActive) {
        return cooldownSecondsLeft <= 0 && !enemyNearby && !sabotageActive;
    }

    public static boolean alliedTeams(String playerTeam, String rallyTeam) {
        return playerTeam != null && rallyTeam != null
                && !playerTeam.isBlank() && playerTeam.equals(rallyTeam);
    }

    public static boolean opposingTeams(String playerTeam, String rallyTeam) {
        return playerTeam != null && rallyTeam != null
                && !playerTeam.isBlank() && !rallyTeam.isBlank()
                && !playerTeam.equals(rallyTeam);
    }

    /** Управлять точкой может только лидер существующего отряда при включённой подсистеме. */
    public static boolean canManage(boolean enabled, boolean hasTeam, boolean inSquad, boolean leader) {
        return enabled && hasTeam && inSquad && leader;
    }

    /** Разрешает заменить точку только в её двухминутное окно перестановки. */
    public static boolean canRelocate(long nowTick, long relocateUntilTick) {
        return relocateUntilTick > nowTick;
    }

    /** Более поздний из независимых персональных КД. */
    public static long laterCooldown(long firstUntilTick, long secondUntilTick) {
        return Math.max(firstUntilTick, secondUntilTick);
    }

}
