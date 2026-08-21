package ru.liko.pjmbasemod.common.kit;

/** Чистая политика сохранения Curios без зависимости от Minecraft и Curios API. */
final class KitCurioPolicy {

    private KitCurioPolicy() {}

    static boolean shouldKeepExisting(boolean preserveOccupied, boolean selectedAlreadyEquipped,
                                      boolean occupied) {
        return selectedAlreadyEquipped || (preserveOccupied && occupied);
    }
}
