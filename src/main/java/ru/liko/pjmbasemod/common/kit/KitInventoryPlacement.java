package ru.liko.pjmbasemod.common.kit;

/** Чистые правила выбора диапазона инвентаря при выдаче кита. */
final class KitInventoryPlacement {

    static final int HOTBAR_SIZE = 9;

    private KitInventoryPlacement() {}

    /** Боеприпасы начинают поиск после hotbar, остальные предметы — с нулевого слота. */
    static int firstSlot(boolean ammo) {
        return ammo ? HOTBAR_SIZE : 0;
    }
}
