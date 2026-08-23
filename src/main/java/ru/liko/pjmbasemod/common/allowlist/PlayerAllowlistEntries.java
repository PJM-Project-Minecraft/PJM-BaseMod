package ru.liko.pjmbasemod.common.allowlist;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Чистая модель allowlist: UUID определяет доступ, имя нужно только для админского списка. */
public final class PlayerAllowlistEntries {

    private final Map<UUID, String> namesById = new LinkedHashMap<>();

    public PlayerAllowlistEntries() {
    }

    public PlayerAllowlistEntries(Collection<Entry> entries) {
        if (entries == null) return;
        for (Entry entry : entries) {
            if (entry != null && entry.playerId() != null) {
                namesById.put(entry.playerId(), safeName(entry.lastKnownName()));
            }
        }
    }

    /** @return true, если UUID добавлен впервые. Повторное добавление обновляет имя. */
    public boolean add(UUID playerId, String lastKnownName) {
        if (playerId == null) return false;
        return namesById.put(playerId, safeName(lastKnownName)) == null;
    }

    public boolean remove(UUID playerId) {
        return playerId != null && namesById.remove(playerId) != null;
    }

    public boolean contains(UUID playerId) {
        return playerId != null && namesById.containsKey(playerId);
    }

    public String nameOf(UUID playerId) {
        return playerId == null ? null : namesById.get(playerId);
    }

    public List<Entry> snapshot() {
        return namesById.entrySet().stream()
                .map(entry -> new Entry(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(Entry::lastKnownName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(entry -> entry.playerId().toString()))
                .toList();
    }

    private static String safeName(String name) {
        return name == null || name.isBlank() ? "unknown" : name.trim();
    }

    public record Entry(UUID playerId, String lastKnownName) {
    }
}
