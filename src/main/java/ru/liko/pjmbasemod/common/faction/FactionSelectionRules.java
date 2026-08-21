package ru.liko.pjmbasemod.common.faction;

import ru.liko.pjmbasemod.common.role.CombatRole;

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

    /** Экран выбора фракции больше не назначает специальные роли. */
    public static CombatRole initialRole() {
        return CombatRole.DEFAULT;
    }

    /** Страховочный выход из lobby для серверов без раундового режима. */
    public static boolean shouldReturnFromLobby(boolean matchEnabled, boolean hasCombatTeam) {
        return !matchEnabled && hasCombatTeam;
    }
}
