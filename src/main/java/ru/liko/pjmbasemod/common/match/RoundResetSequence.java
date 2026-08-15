package ru.liko.pjmbasemod.common.match;

import java.util.function.IntSupplier;

/**
 * Порядок операций на границе раунда, от которого зависит экран выбора фракции.
 * Scoreboard — источник истины для {@code FactionMenuService}: старые команды необходимо
 * снять до очистки данных и повторной синхронизации игроков, иначе меню увидит прежнюю
 * фракцию и решит, что новый выбор не нужен.
 */
public final class RoundResetSequence {

    private RoundResetSequence() {}

    public static int removeTeamsBeforeReset(IntSupplier removeTeams, Runnable resetAndResync) {
        int removed = removeTeams.getAsInt();
        resetAndResync.run();
        return removed;
    }
}
