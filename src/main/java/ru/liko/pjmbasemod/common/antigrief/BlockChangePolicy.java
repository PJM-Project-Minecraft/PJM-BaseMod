package ru.liko.pjmbasemod.common.antigrief;

/**
 * Связывает журнал восстановления карты и antigrief в одной точке.
 * Журнал наблюдает уже разрешённые изменения, но сам по себе никогда не выдаёт игроку право
 * менять блоки: это решает только {@link AntiGriefService}.
 */
public final class BlockChangePolicy {

    private BlockChangePolicy() {}

    public static boolean shouldCancel(boolean ignoredMapRestoreRecording, boolean antiGriefAllows) {
        return !antiGriefAllows;
    }
}
