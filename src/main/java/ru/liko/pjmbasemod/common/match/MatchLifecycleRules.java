package ru.liko.pjmbasemod.common.match;

/**
 * Чистые правила перехода между смертью и итогами раунда.
 * Не зависит от Minecraft, чтобы граничный lifecycle покрывался быстрыми тестами.
 */
public final class MatchLifecycleRules {

    private MatchLifecycleRules() {}

    /** Экран итогов всегда важнее позднего кастомного или vanilla-экрана смерти. */
    public static boolean suppressDeathScreen(String phaseName, boolean resultsScreenOpen) {
        return resultsScreenOpen
                || MatchPhase.RESULTS.name().equalsIgnoreCase(phaseName == null ? "" : phaseName);
    }

    /** Мёртвый игрок в фазе итогов должен быть возрождён сервером на ближайшем тике. */
    public static boolean needsRecovery(MatchPhase phase, boolean deadOrDying) {
        return phase == MatchPhase.RESULTS && deadOrDying;
    }
}
