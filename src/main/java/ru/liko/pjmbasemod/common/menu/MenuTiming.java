package ru.liko.pjmbasemod.common.menu;

/**
 * Арифметика циклов меню: какой элемент показываем и насколько проявлен следующий.
 *
 * <p>Чистый класс без импортов Minecraft — покрыт юнит-тестами (образец: {@code MatchRules}).
 * Используется и слайд-шоу фона, и ротацией подсказок на экранах подключения.</p>
 */
public final class MenuTiming {

    private MenuTiming() {}

    /**
     * Индекс элемента цикла для прошедшего времени.
     *
     * @param elapsedMs время с начала цикла; отрицательное считается нулём
     * @param periodMs  длительность одного элемента; ноль и меньше — всегда первый элемент
     * @param count     размер цикла; ноль и меньше — всегда 0
     */
    public static int indexAt(long elapsedMs, long periodMs, int count) {
        if (count <= 0 || periodMs <= 0 || elapsedMs <= 0) return 0;
        return (int) ((elapsedMs / periodMs) % count);
    }

    /**
     * Прогресс кросс-фейда в хвосте текущего периода: 0 — следующий элемент ещё не виден,
     * 1 — проявлен полностью. Фейд длиннее периода обрезается по периоду.
     */
    public static float fadeAt(long elapsedMs, long periodMs, long fadeMs) {
        if (periodMs <= 0 || fadeMs <= 0 || elapsedMs < 0) return 0f;
        long fade = Math.min(fadeMs, periodMs);
        long inPeriod = elapsedMs % periodMs;
        long fadeStart = periodMs - fade;
        if (inPeriod < fadeStart) return 0f;
        float t = (inPeriod - fadeStart) / (float) fade;
        return Math.min(1f, Math.max(0f, t));
    }
}
