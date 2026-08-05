package ru.liko.pjmbasemod.common.faction;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Состояние выборов командира одной фракции: кандидаты в порядке подачи заявок,
 * голоса лидеров отрядов и дедлайн окна.
 *
 * <p>Непeрсистентно намеренно: окно живёт {@code commander.voteSeconds} (по умолчанию
 * минуту), переживать рестарт сервера ему незачем — после рестарта всё равно нет ни
 * лидеров онлайн, ни кворума. Реестр статический, ключ — id scoreboard-команды.</p>
 */
public final class CommanderElection {

    private static final Map<String, CommanderElection> BY_TEAM = new LinkedHashMap<>();
    /** Голоса за снятие действующего командира: команда → UUID проголосовавших лидеров. */
    private static final Map<String, Set<UUID>> RECALLS = new LinkedHashMap<>();

    private final String teamId;
    private final List<UUID> candidates = new ArrayList<>();
    private final Map<UUID, String> names = new LinkedHashMap<>();
    /** Избиратель → кандидат. Переголосовать можно: запись перезаписывается. */
    private final Map<UUID, UUID> votes = new LinkedHashMap<>();
    private final long deadlineMs;

    private CommanderElection(String teamId, long deadlineMs) {
        this.teamId = teamId;
        this.deadlineMs = deadlineMs;
    }

    // ===== реестр =====

    @Nullable
    public static CommanderElection active(String teamId) {
        return BY_TEAM.get(teamId);
    }

    public static CommanderElection open(String teamId, long deadlineMs) {
        CommanderElection election = new CommanderElection(teamId, deadlineMs);
        BY_TEAM.put(teamId, election);
        return election;
    }

    public static void close(String teamId) {
        BY_TEAM.remove(teamId);
    }

    /** Копия для обхода в тике: резолв выборов удаляет их из реестра прямо по ходу. */
    public static List<CommanderElection> all() {
        return List.copyOf(BY_TEAM.values());
    }

    /** Голоса за снятие командира фракции. Живут, пока командир не сменился. */
    public static Set<UUID> recallVotes(String teamId) {
        return RECALLS.computeIfAbsent(teamId, id -> new LinkedHashSet<>());
    }

    public static void clearRecall(String teamId) {
        RECALLS.remove(teamId);
    }

    /** Полный сброс — сброс раунда отменяет и выборы, и накопленные голоса за снятие. */
    public static void clearAll() {
        BY_TEAM.clear();
        RECALLS.clear();
    }

    // ===== состояние выборов =====

    public String teamId() {
        return teamId;
    }

    public long deadlineMs() {
        return deadlineMs;
    }

    public boolean expired(long nowMs) {
        return nowMs >= deadlineMs;
    }

    public int secondsLeft(long nowMs) {
        return (int) Math.max(0L, (deadlineMs - nowMs + 999L) / 1000L);
    }

    public List<UUID> candidates() {
        return List.copyOf(candidates);
    }

    public boolean isCandidate(UUID playerId) {
        return candidates.contains(playerId);
    }

    /** @return {@code false}, если заявка уже подана */
    public boolean addCandidate(UUID playerId, String name) {
        if (candidates.contains(playerId)) return false;
        candidates.add(playerId);
        names.put(playerId, name);
        return true;
    }

    /** Кандидат перестал быть лидером отряда — заявка снимается вместе с голосами за него. */
    public void removeCandidate(UUID playerId) {
        if (!candidates.remove(playerId)) return;
        names.remove(playerId);
        votes.values().removeIf(playerId::equals);
    }

    public String nameOf(UUID playerId) {
        return names.getOrDefault(playerId, "");
    }

    /** Имена кандидатов в порядке подачи заявок — для GUI и уведомлений. */
    public List<String> candidateNames() {
        List<String> result = new ArrayList<>(candidates.size());
        for (UUID candidate : candidates) result.add(nameOf(candidate));
        return result;
    }

    @Nullable
    public UUID candidateByName(String name) {
        for (UUID candidate : candidates) {
            if (nameOf(candidate).equalsIgnoreCase(name)) return candidate;
        }
        return null;
    }

    public void vote(UUID voter, UUID candidate) {
        votes.put(voter, candidate);
    }

    public Collection<UUID> votes() {
        return List.copyOf(votes.values());
    }

    public int voteCount() {
        return votes.size();
    }

    @Nullable
    public UUID winner() {
        return CommanderVote.winner(candidates, votes.values());
    }
}
