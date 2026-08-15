package ru.liko.pjmbasemod.common.match;

/** Правило массовой очистки entity на границе раунда. */
public final class RoundEntityCleanupRules {

    private RoundEntityCleanupRules() {}

    /** Лобби и игроков очистка никогда не затрагивает; всё остальное относится к полю боя. */
    public static boolean shouldRemove(boolean lobbyDimension, boolean playerEntity) {
        return !lobbyDimension && !playerEntity;
    }
}
