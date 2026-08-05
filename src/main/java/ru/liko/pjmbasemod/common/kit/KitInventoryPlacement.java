package ru.liko.pjmbasemod.common.kit;

/** Чистые правила выбора диапазона инвентаря при выдаче кита. */
final class KitInventoryPlacement {

    static final int HOTBAR_SIZE = 9;
    static final int MAIN_INVENTORY_SLOTS = 27;

    private KitInventoryPlacement() {}

    /** Боеприпасы начинают поиск после hotbar, остальные предметы — с нулевого слота. */
    static int firstSlot(boolean ammo) {
        return ammo ? HOTBAR_SIZE : 0;
    }

    /** Максимум, который физически может занять основной инвентарь при пустых 27 слотах. */
    static int maxAmmoCount(int maxStackSize) {
        return Math.max(1, maxStackSize) * MAIN_INVENTORY_SLOTS;
    }
}
