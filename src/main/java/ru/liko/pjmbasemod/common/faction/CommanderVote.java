package ru.liko.pjmbasemod.common.faction;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Чистый подсчёт голосов на выборах командира фракции — без единого импорта Minecraft,
 * чтобы покрываться юнит-тестами (тестовый sourceSet собирается без игры на classpath).
 * Образец — {@code common/match/MatchRules}: вся арифметика здесь, состояние мира —
 * в {@link CommanderElection} и {@link FactionCommanderService}.
 */
public final class CommanderVote {

    private CommanderVote() {}

    /**
     * Голоса по кандидатам. Кандидат без голосов остаётся в карте с нулём; голос за
     * не-кандидата (снял заявку, вышел из отряда) молча отбрасывается.
     */
    public static Map<UUID, Integer> tally(List<UUID> candidates, Collection<UUID> votes) {
        Map<UUID, Integer> result = new LinkedHashMap<>();
        for (UUID candidate : candidates) result.put(candidate, 0);
        for (UUID vote : votes) {
            Integer current = result.get(vote);
            if (current != null) result.put(vote, current + 1);
        }
        return result;
    }

    /**
     * Победитель выборов: максимум голосов, при равенстве — подавший заявку раньше.
     * Порядок в {@code candidates} и есть порядок подачи заявок.
     *
     * <p>Ноль голосов — частный случай равенства, значит пост достаётся первому
     * заявившемуся; единственный кандидат побеждает без голосования вообще.
     * Кандидатов нет — победителя нет.</p>
     */
    @Nullable
    public static UUID winner(List<UUID> candidates, Collection<UUID> votes) {
        if (candidates.isEmpty()) return null;
        Map<UUID, Integer> tally = tally(candidates, votes);
        UUID best = null;
        int bestVotes = -1;
        // Идём в порядке подачи заявок и берём строгое «>»: при равенстве остаётся тот,
        // кто встретился раньше, — это и есть правило тай-брейка.
        for (UUID candidate : candidates) {
            int value = tally.getOrDefault(candidate, 0);
            if (value > bestVotes) {
                bestVotes = value;
                best = candidate;
            }
        }
        return best;
    }

    /**
     * Строгое большинство электората: {@code votes * 2 > electorate}. Нужно для снятия
     * командира — половины голосов не хватает ни при чётном, ни при нечётном числе лидеров.
     * Пустой электорат большинства не даёт никогда.
     */
    public static boolean strictMajority(int votes, int electorate) {
        return electorate > 0 && votes * 2 > electorate;
    }

    /** Сколько голосов нужно для строгого большинства при данном электорате. */
    public static int votesNeeded(int electorate) {
        return electorate <= 0 ? 0 : electorate / 2 + 1;
    }

    /**
     * Электорат снятия командира: лидеры отрядов онлайн без самого действующего
     * командира. В Squad снимают лидеры, а не тот, кого снимают, — иначе командир
     * голосовал бы за собственное сохранение и при двух лидерах (он и ещё один)
     * снятие было бы недостижимо в принципе.
     */
    public static int recallElectorate(Collection<UUID> leadersOnline, UUID commander) {
        int count = 0;
        for (UUID leader : leadersOnline) {
            if (!leader.equals(commander)) count++;
        }
        return count;
    }

    /**
     * Итог голосования за снятие: строгое большинство от {@link #recallElectorate},
     * то есть без самого командира. Его голос (если бы просочился мимо серверной
     * проверки «нельзя голосовать за своё снятие») в подсчёт тоже не идёт —
     * командира нет ни в знаменателе, ни в числителе.
     */
    public static boolean recallPasses(Collection<UUID> votes, Collection<UUID> leadersOnline, UUID commander) {
        int electorate = recallElectorate(leadersOnline, commander);
        int count = 0;
        for (UUID vote : votes) {
            if (!vote.equals(commander)) count++;
        }
        return strictMajority(count, electorate);
    }
}
