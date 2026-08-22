package ru.liko.pjmbasemod.common.hud;

/** Единая политика видимости здоровья для обычного состояния и нокдауна. */
public final class TraumaHudVisibility {
    private TraumaHudVisibility() {}

    public static boolean showVanillaPlayerHealth(boolean configured, boolean downed) {
        return configured && !downed;
    }

    public static boolean showTraumaHealthBar(boolean vanillaConfigured, boolean downed) {
        return !vanillaConfigured && !downed;
    }

    /** Регдолл является транспортом, поэтому ваниль рисует его здоровье как сердца ездового существа. */
    public static boolean hideVehicleHealth(boolean downed) {
        return downed;
    }
}
