package ru.liko.pjmbasemod.common.faction;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Чистое правило балансировки уже отфильтрованных участвующих фракций. */
public final class TeamBalanceRules {

    private TeamBalanceRules() {}

    public record Decision(boolean allowed, String suggestedTeamId) {}

    public static Decision check(Map<String, Integer> playingCounts, List<String> configuredOrder,
                                 String targetTeamId, int minPlayers, int maxSharePercent) {
        if (targetTeamId == null || targetTeamId.isBlank() || playingCounts == null
                || playingCounts.isEmpty()) return new Decision(false, targetTeamId);
        String target = targetTeamId.toLowerCase(Locale.ROOT);
        if (!playingCounts.containsKey(target)) return new Decision(false, targetTeamId);

        int minCount = playingCounts.values().stream().mapToInt(value -> Math.max(0, value)).min().orElse(0);
        int totalExcludingPlayer = playingCounts.values().stream()
                .mapToInt(value -> Math.max(0, value)).sum();
        String suggested = smallestTeam(playingCounts, configuredOrder, minCount, targetTeamId);
        if (totalExcludingPlayer + 1 < Math.max(1, minPlayers)) {
            return new Decision(true, targetTeamId);
        }

        int targetCount = Math.max(0, playingCounts.getOrDefault(target, 0));
        if (targetCount <= minCount) return new Decision(true, targetTeamId);

        int newCount = targetCount + 1;
        int newTotal = Math.max(1, totalExcludingPlayer + 1);
        boolean withinShare = (long) newCount * 100L <= (long) maxSharePercent * newTotal;
        return new Decision(withinShare, suggested);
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
