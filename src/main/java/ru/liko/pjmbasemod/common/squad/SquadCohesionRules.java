package ru.liko.pjmbasemod.common.squad;

/** Чистые правила множителя награды за присутствие рядом активного соквадника. */
public final class SquadCohesionRules {

    private SquadCohesionRules() {}

    /** Положительная награда округляется до ближайшего целого; штрафы не усиливаются. */
    public static int applyRewardMultiplier(int reward, double multiplier) {
        if (reward <= 0 || multiplier <= 1.0) return reward;
        return (int) Math.round(reward * multiplier);
    }
}
