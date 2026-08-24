package ru.liko.pjmbasemod.common.construction;

import ru.liko.pjmbasemod.common.match.MatchPhase;

/** Чистые правила общей ёмкости отделения для мешков с песком. */
public final class SandbagRules {
    public static final int SQUAD_CAPACITY = 24;

    private SandbagRules() {
    }

    public static int cost(PlacementKind kind) {
        return switch (kind) {
            case HIGH_SANDBAG_WALL -> 1;
            case HIGH_SANDBAG_CORNER -> 2;
            default -> 0;
        };
    }

    public static boolean hasCapacity(int used, PlacementKind kind) {
        int cost = cost(kind);
        return cost > 0 && used >= 0 && used + cost <= SQUAD_CAPACITY;
    }

    public static boolean isConstructionPhase(MatchPhase phase) {
        return phase == MatchPhase.STAGING || phase == MatchPhase.BATTLE;
    }
}
