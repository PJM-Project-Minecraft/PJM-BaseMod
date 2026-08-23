package ru.liko.pjmbasemod.common.hud;

import ru.liko.pjmbasemod.trauma.Config;

/** Единая политика видимости здоровья для обычного состояния и нокдауна. */
public final class TraumaHudVisibility {
    private TraumaHudVisibility() {}

    public static boolean showVanillaPlayerHealth(boolean configured, boolean downed) {
        return configured && !downed;
    }

    public static boolean showTraumaHealthBar(boolean vanillaConfigured, boolean downed) {
        return !vanillaConfigured && !downed;
    }

    public static boolean showTraumaHealthBar(boolean vanillaConfigured, boolean downed,
                                              Config.HudPresentation presentation,
                                              Config.MedicalDifficulty difficulty,
                                              Config.GuiPosition position) {
        if (!showTraumaHealthBar(vanillaConfigured, downed) || position == Config.GuiPosition.DISABLED) {
            return false;
        }
        return presentation == Config.HudPresentation.FULL
                || presentation == Config.HudPresentation.AUTO && difficulty != Config.MedicalDifficulty.SQUAD;
    }

    /** Регдолл является транспортом, поэтому ваниль рисует его здоровье как сердца ездового существа. */
    public static boolean hideVehicleHealth(boolean downed) {
        return downed;
    }
}
