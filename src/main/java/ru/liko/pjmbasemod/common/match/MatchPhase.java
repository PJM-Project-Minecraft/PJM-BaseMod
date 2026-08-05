package ru.liko.pjmbasemod.common.match;

import javax.annotation.Nullable;

/**
 * Фаза раунда. Порядок объявления — порядок цикла: после RESULTS снова LOBBY.
 *
 * <p>LOBBY — все в лобби-дименшене, выбор фракции; STAGING — на базах, выход заблокирован;
 * BATTLE — идёт захват и текут тикеты; RESULTS — итоги, затем сброс раунда.</p>
 */
public enum MatchPhase {
    LOBBY,
    STAGING,
    BATTLE,
    RESULTS;

    /** Следующая фаза по кругу. */
    public MatchPhase next() {
        return values()[(ordinal() + 1) % values().length];
    }

    /** Разбор имени из NBT или команды; мусор и null — LOBBY (безопасный старт). */
    public static MatchPhase byName(@Nullable String name) {
        if (name == null) return LOBBY;
        for (MatchPhase phase : values()) {
            if (phase.name().equalsIgnoreCase(name)) return phase;
        }
        return LOBBY;
    }
}
