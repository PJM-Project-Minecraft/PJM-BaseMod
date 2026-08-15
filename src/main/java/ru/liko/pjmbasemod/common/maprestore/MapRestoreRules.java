package ru.liko.pjmbasemod.common.maprestore;

/** Чистые правила включения журнала изменений карты. */
public final class MapRestoreRules {

    private MapRestoreRules() {}

    public static boolean shouldRecord(boolean enabled, boolean paused, boolean restoring,
                                       String configuredDimension, String actualDimension) {
        return enabled && !paused && !restoring
                && configuredDimension != null
                && configuredDimension.equals(actualDimension);
    }
}
