package ru.liko.pjmbasemod.common.match;

/** Правило массовой очистки entity на границе раунда. */
public final class RoundEntityCleanupRules {

    private RoundEntityCleanupRules() {}

    /**
     * Лобби, игроков и сущности PJM не трогаем. Техника гаража может принадлежать другому
     * моду, поэтому для неё нужен отдельный признак, а не только namespace типа entity.
     */
    public static boolean shouldRemove(boolean lobbyDimension, boolean playerEntity,
                                       boolean pjmEntity, boolean garageVehicle) {
        return !lobbyDimension && !playerEntity && !pjmEntity && !garageVehicle;
    }
}
