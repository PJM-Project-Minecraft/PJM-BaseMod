package ru.liko.pjmbasemod.common.parkour;

/** Коррекция времени клиентской анимации на сетевую задержку. */
public final class VaultTiming {

    /**
     * The packet carries a server world tick, not a guaranteed shared clock.
     * A much larger apparent delay is usually a client/server time offset;
     * advancing straight to the final tick makes the model and camera snap.
     */
    private static final int MAX_VISUAL_FAST_FORWARD_TICKS = 5;

    private VaultTiming() {}

    /**
     * Сколько тиков анимации ещё нужно показать после получения пакета.
     * На integrated server задержка нулевая; на dedicated server пройденные
     * server ticks вычитаются, чтобы клиент не шёл по той же траектории позади сервера.
     */
    public static int remainingTicks(long serverStartTick, long clientNowTick, int durationTicks) {
        int duration = Math.max(1, durationTicks);
        return duration - elapsedTicks(serverStartTick, clientNowTick, duration);
    }

    /** Keeps the client animation and its visible OBB frame on the same local clock. */
    public static int elapsedTicks(long serverStartTick, long clientNowTick, int durationTicks) {
        int duration = Math.max(1, durationTicks);
        long measured = Math.max(0L, clientNowTick - serverStartTick);
        int maximum = Math.min(duration - 1, MAX_VISUAL_FAST_FORWARD_TICKS);
        return (int) Math.min(measured, maximum);
    }
}
