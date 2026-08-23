package ru.liko.pjmbasemod.common.antigrief;

/** Чистое правило запрета поднятия предметов с земли. */
public final class ItemPickupPolicy {

    private ItemPickupPolicy() {}

    public static boolean shouldCancel(boolean survivalMode) {
        return survivalMode;
    }
}
