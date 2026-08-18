package ru.liko.pjmbasemod.common.kit;

/** Чистые правила расчёта выдаваемого боезапаса TACZ. */
public final class KitAmmoRules {

    private KitAmmoRules() {}

    public static int effectiveMagazineSize(int baseSize, int assembledSize) {
        return assembledSize > 0 ? assembledSize : Math.max(0, baseSize);
    }

    public static int spareRounds(int magazines, int effectiveMagazineSize) {
        if (magazines <= 0 || effectiveMagazineSize <= 0) return 0;
        return Math.multiplyExact(magazines, effectiveMagazineSize);
    }
}
