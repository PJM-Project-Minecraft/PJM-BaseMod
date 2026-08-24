package ru.liko.pjmbasemod.common.construction;

import java.util.HashMap;
import java.util.Map;

/** Независимый от сущностей счётчик занятой ёмкости по отделениям. */
public final class SandbagBudgetLedger {
    private final Map<SquadKey, Integer> usedBySquad = new HashMap<>();

    public int used(SquadKey squad) {
        return usedBySquad.getOrDefault(squad, 0);
    }

    public boolean tryReserve(SquadKey squad, PlacementKind kind) {
        int used = used(squad);
        if (!SandbagRules.hasCapacity(used, kind)) return false;
        usedBySquad.put(squad, used + SandbagRules.cost(kind));
        return true;
    }

    public void onRemoved(SquadKey squad, PlacementKind kind, SandbagRemovalReason reason) {
        if (!reason.refundsCapacity()) return;
        int remaining = Math.max(0, used(squad) - SandbagRules.cost(kind));
        if (remaining == 0) usedBySquad.remove(squad);
        else usedBySquad.put(squad, remaining);
    }

    public void clearForRoundReset() {
        usedBySquad.clear();
    }

    public Map<SquadKey, Integer> snapshot() {
        return Map.copyOf(usedBySquad);
    }

    public void restore(SquadKey squad, int used) {
        int clamped = Math.max(0, Math.min(SandbagRules.SQUAD_CAPACITY, used));
        if (clamped == 0) usedBySquad.remove(squad);
        else usedBySquad.put(squad, clamped);
    }

    public record SquadKey(String teamId, int squadId) {
        public SquadKey {
            teamId = teamId == null ? "" : teamId.trim().toLowerCase(java.util.Locale.ROOT);
        }
    }
}
