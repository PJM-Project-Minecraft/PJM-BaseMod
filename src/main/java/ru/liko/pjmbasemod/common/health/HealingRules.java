package ru.liko.pjmbasemod.common.health;

/** Серверные правила восстановления здоровья игрока. */
public final class HealingRules {

    private HealingRules() {}

    /** При отключённом голоде запрещаем и естественное, и предметное лечение игрока. */
    public static boolean isHealingAllowed(boolean disableHunger) {
        return !disableHunger;
    }
}
