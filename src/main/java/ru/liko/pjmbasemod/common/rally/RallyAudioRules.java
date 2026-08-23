package ru.liko.pjmbasemod.common.rally;

/** Общая политика ambient-звука для двух вариантов сущности ралли. */
public final class RallyAudioRules {

    private RallyAudioRules() {}

    public static boolean hasAmbientSound(boolean standaloneAmmoPallet) {
        return !standaloneAmmoPallet;
    }
}
