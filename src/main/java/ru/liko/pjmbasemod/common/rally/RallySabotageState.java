package ru.liko.pjmbasemod.common.rally;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.UUID;

/**
 * Персистентный отсчёт уничтожения Rally Point.
 * Абсолютный deadline даёт активному таймеру переживать сохранения мира,
 * а {@code remainingTicks} хранит точный остаток после остановки союзником.
 */
public record RallySabotageState(long remainingTicks, long endsAtTick,
                                 @Nullable UUID attackerId) {

    public static final long DURATION_TICKS = 30L * 20L;

    public RallySabotageState {
        remainingTicks = Math.max(0L, Math.min(DURATION_TICKS, remainingTicks));
        endsAtTick = Math.max(0L, endsAtTick);
        if (endsAtTick == 0L) attackerId = null;
    }

    public static RallySabotageState fresh() {
        return new RallySabotageState(DURATION_TICKS, 0L, null);
    }

    public boolean active() {
        return endsAtTick > 0L;
    }

    public long remaining(long nowTick) {
        return active() ? Math.max(0L, endsAtTick - nowTick) : remainingTicks;
    }

    public boolean expired(long nowTick) {
        return active() && endsAtTick <= nowTick;
    }

    public RallySabotageState start(long nowTick, UUID attackerId) {
        Objects.requireNonNull(attackerId, "attackerId");
        long remaining = remaining(nowTick);
        return new RallySabotageState(remaining, nowTick + remaining, attackerId);
    }

    public RallySabotageState pause(long nowTick) {
        return new RallySabotageState(remaining(nowTick), 0L, null);
    }
}
