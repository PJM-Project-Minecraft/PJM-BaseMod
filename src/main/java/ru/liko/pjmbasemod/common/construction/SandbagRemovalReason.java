package ru.liko.pjmbasemod.common.construction;

/** Причина удаления определяет, возвращается ли отделению занятая ёмкость. */
public enum SandbagRemovalReason {
    MANUAL_DISMANTLE(true),
    DESTROYED(false),
    ROUND_CLEANUP(false);

    private final boolean refundsCapacity;

    SandbagRemovalReason(boolean refundsCapacity) {
        this.refundsCapacity = refundsCapacity;
    }

    public boolean refundsCapacity() {
        return refundsCapacity;
    }
}
