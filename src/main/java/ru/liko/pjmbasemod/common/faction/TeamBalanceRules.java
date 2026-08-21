package ru.liko.pjmbasemod.common.faction;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Чистое правило балансировки уже отфильтрованных участвующих фракций. */
public final class TeamBalanceRules {

    private TeamBalanceRules() {}

    public record Decision(boolean allowed, String suggestedTeamId) {}

    /**
     * В автобалансе участвуют только публичные живые фракции текущего сценария.
     * Закрытые фракции комплектуются приглашениями и не должны создавать ложный минимум.
     */
    public static boolean includeTeam(boolean inviteOnly, boolean playing, boolean eliminated) {
        return !inviteOnly && playing && !eliminated;
    }

    /**
     * Модель выбора стороны как в Reforger: игрок сам выбирает фракцию, но увеличить уже
     * более многочисленную публичную сторону нельзя. При равенстве доступны все стороны;
     * после выбора разница между минимумом и выбранной стороной остаётся не больше одного.
     */
    public static Decision check(Map<String, Integer> playingCounts, List<String> configuredOrder,
                                 String targetTeamId) {
        if (targetTeamId == null || targetTeamId.isBlank() || playingCounts == null
                || playingCounts.isEmpty()) return new Decision(false, targetTeamId);
        String target = targetTeamId.toLowerCase(Locale.ROOT);
        if (!playingCounts.containsKey(target)) return new Decision(false, targetTeamId);

        int minCount = playingCounts.values().stream().mapToInt(value -> Math.max(0, value)).min().orElse(0);
        String suggested = smallestTeam(playingCounts, configuredOrder, minCount, targetTeamId);
        int targetCount = Math.max(0, playingCounts.getOrDefault(target, 0));
        return new Decision(targetCount <= minCount, suggested);
    }

    private static String smallestTeam(Map<String, Integer> counts, List<String> order,
                                       int minCount, String fallback) {
        if (order != null) {
            for (String teamId : order) {
                if (teamId == null) continue;
                Integer count = counts.get(teamId.toLowerCase(Locale.ROOT));
                if (count != null && count == minCount) return teamId;
            }
        }
        return fallback;
    }
}
