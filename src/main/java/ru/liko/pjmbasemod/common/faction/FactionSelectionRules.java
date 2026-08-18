package ru.liko.pjmbasemod.common.faction;

/** Чистые правила обязательного первого выбора фракции. */
public final class FactionSelectionRules {

    private FactionSelectionRules() {}

    /**
     * Завершённая когда-то запись выбора не заменяет фактическую scoreboard-команду:
     * игрок без боевой фракции всегда должен оказаться в лобби и увидеть выбор.
     */
    public static boolean needsFirstJoinSelection(boolean hasCombatTeam) {
        return !hasCombatTeam;
    }
}
