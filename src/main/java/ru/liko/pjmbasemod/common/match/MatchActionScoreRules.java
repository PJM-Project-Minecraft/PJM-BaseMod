package ru.liko.pjmbasemod.common.match;

/**
 * Веса базовых боевых действий в личном счёте раунда.
 *
 * <p>В бою используются отдельные веса из {@code config.json → match}; вне боя — XP-награды
 * из {@code ranks.json}. Это не даёт отключению или перебалансировке рангов случайно менять
 * соревновательный счёт раунда.</p>
 */
public final class MatchActionScoreRules {

    private MatchActionScoreRules() {}

    public static int enemyKill(int xpReward, int matchScore, boolean matchBattle) {
        return actionScore(xpReward, matchScore, matchBattle);
    }

    public static int capturePoint(int xpReward, int matchScore, boolean matchBattle) {
        return actionScore(xpReward, matchScore, matchBattle);
    }

    private static int actionScore(int xpReward, int matchScore, boolean matchBattle) {
        return matchBattle ? matchScore : xpReward;
    }
}
