package ru.liko.pjmbasemod.common.tutorial;

import javax.annotation.Nullable;

/**
 * Шаги обучающей цепочки в порядке прохождения. Индекс шага = его {@code ordinal()};
 * значение {@link #DONE_INDEX} в {@link TutorialSavedData} означает «обучение пройдено».
 *
 * <p>Порядок неслучаен: сначала одиночные действия в тылу (фракция, карта, склад), затем
 * социальные (отряд, рация), затем бой (точка, убийство).</p>
 *
 * <p>{@link #geographic()} — есть ли у шага точка на карте. Только такие шаги подлежат
 * автопропуску: для остальных {@code targetFor == null} — норма, а не отсутствие цели.</p>
 */
public enum TutorialStep {
    FACTION("faction", false),
    MAP("map", false),
    WAREHOUSE("warehouse", true),
    SQUAD("squad", false),
    GARAGE("garage", true),
    RADIO("radio", false),
    CAPTURE("capture", true),
    KILL("kill", false);

    /** Индекс терминального состояния «обучение пройдено» — корректен по построению. */
    public static final int DONE_INDEX = values().length;

    private final String id;
    private final boolean geographic;

    TutorialStep(String id, boolean geographic) {
        this.id = id;
        this.geographic = geographic;
    }

    public String id() { return id; }

    public boolean geographic() { return geographic; }

    public String titleKey() { return "gui.pjmbasemod.tutorial.step." + id + ".title"; }

    public String descKey() { return "gui.pjmbasemod.tutorial.step." + id + ".desc"; }

    @Nullable
    public static TutorialStep byIndex(int index) {
        TutorialStep[] all = values();
        return index < 0 || index >= all.length ? null : all[index];
    }
}
