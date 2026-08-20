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

    /** Поздно вошедший боец должен попасть на базу, а не на сохранённую ванильную позицию. */
    public static boolean needsBaseSpawnAfterLogin(MatchPhase phase) {
        return phase == MatchPhase.STAGING || phase == MatchPhase.BATTLE;
    }

    /** Боевые события принимаются только до дедлайна, а не до следующей секундной проверки. */
    public static boolean battleOpen(MatchPhase phase, long phaseEndsAtMs, long nowMs) {
        return phase == MatchPhase.BATTLE && nowMs < phaseEndsAtMs;
    }

    /** В матче точку оспаривает только участвующая и ещё не выбывшая фракция. */
    public static boolean canContestCapture(boolean matchEnabled, boolean teamPlaying,
                                            boolean teamEliminated) {
        return !matchEnabled || teamPlaying && !teamEliminated;
    }

    /** Следующая страница итогов; {@code -1} означает, что экран пора закрыть. */
    public static int nextResultsPage(int currentPage, int pageCount) {
        int pages = Math.max(1, pageCount);
        return currentPage + 1 < pages ? currentPage + 1 : -1;
    }
}
