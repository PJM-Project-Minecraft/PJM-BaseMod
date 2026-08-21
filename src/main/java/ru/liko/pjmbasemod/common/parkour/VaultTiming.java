package ru.liko.pjmbasemod.common.parkour;

/** Коррекция времени клиентской анимации на сетевую задержку. */
public final class VaultTiming {

    private VaultTiming() {}

    /**
     * Сколько тиков анимации ещё нужно показать после получения пакета.
     * На integrated server задержка нулевая; на dedicated server пройденные
     * server ticks вычитаются, чтобы клиент не шёл по той же траектории позади сервера.
     */
    public static int remainingTicks(long serverStartTick, long clientNowTick, int durationTicks) {
        int duration = Math.max(1, durationTicks);
        long elapsed = Math.max(0L, clientNowTick - serverStartTick);
        return (int) Math.max(1L, duration - Math.min(duration - 1L, elapsed));
    }
}
