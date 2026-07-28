package ru.liko.pjmbasemod.client.tutorial;

import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.TutorialActionPacket;
import ru.liko.pjmbasemod.common.network.packet.TutorialSyncPacket;
import ru.liko.pjmbasemod.common.tutorial.TutorialStep;

import javax.annotation.Nullable;

/** Клиентское зеркало обучения: HUD-плашка и маркер цели на карте. */
public final class ClientTutorialState {

    private static volatile int stepIndex = TutorialStep.DONE_INDEX;
    private static volatile boolean hasTarget;
    private static volatile String targetDim = "";
    private static volatile int targetX;
    private static volatile int targetZ;

    private ClientTutorialState() {}

    public static void update(TutorialSyncPacket packet) {
        stepIndex = packet.stepIndex();
        hasTarget = packet.hasTarget();
        targetDim = packet.targetDim();
        targetX = packet.targetX();
        targetZ = packet.targetZ();
    }

    public static void reset() {
        stepIndex = TutorialStep.DONE_INDEX;
        hasTarget = false;
        targetDim = "";
        targetX = 0;
        targetZ = 0;
    }

    public static int stepIndex() { return stepIndex; }

    @Nullable
    public static TutorialStep step() { return TutorialStep.byIndex(stepIndex); }

    /** Проходит ли игрок обучение прямо сейчас. */
    public static boolean active() { return step() != null; }

    public static boolean hasTarget() { return hasTarget; }

    public static String targetDim() { return targetDim; }

    public static int targetX() { return targetX; }

    public static int targetZ() { return targetZ; }

    /** Отправляет действие по текущему шагу: подтверждение (skip=false) или пропуск (skip=true). */
    public static void sendAction(boolean skip) {
        TutorialStep step = step();
        if (step == null) return;
        PjmNetworking.sendToServer(new TutorialActionPacket(step.ordinal(), skip));
    }
}
