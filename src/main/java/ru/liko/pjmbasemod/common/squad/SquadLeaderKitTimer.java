package ru.liko.pjmbasemod.common.squad;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Чистая модель отсрочки для лидера отряда без набора Squad Leader.
 *
 * <p>Таймер намеренно живёт только в памяти сервера: выйти с сервера — не то же самое,
 * что отказаться от набора, а после рестарта отсчёт начинается заново и игрок видит
 * полный срок в actionbar.</p>
 */
public final class SquadLeaderKitTimer {

    public static final long GRACE_TICKS = 20L * 120L;

    private final Map<UUID, Long> deadlines = new HashMap<>();

    public Outcome update(UUID playerId, boolean requiresSquadLeaderKit, long gameTick) {
        if (playerId == null || !requiresSquadLeaderKit) {
            if (playerId != null) deadlines.remove(playerId);
            return Outcome.none();
        }
        long deadline = deadlines.computeIfAbsent(playerId, ignored -> gameTick + GRACE_TICKS);
        long remaining = Math.max(0L, deadline - gameTick);
        if (remaining == 0L) {
            deadlines.remove(playerId);
            return Outcome.expiredOutcome();
        }
        return Outcome.countdown(remaining);
    }

    public void clear() {
        deadlines.clear();
    }

    public record Outcome(long remainingTicks, boolean expired) {
        static Outcome none() { return new Outcome(0L, false); }
        static Outcome countdown(long remainingTicks) { return new Outcome(remainingTicks, false); }
        static Outcome expiredOutcome() { return new Outcome(0L, true); }
        public boolean active() { return remainingTicks > 0L || expired; }
    }
}
