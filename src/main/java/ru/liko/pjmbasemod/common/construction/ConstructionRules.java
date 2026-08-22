package ru.liko.pjmbasemod.common.construction;

import java.util.Objects;

/** Чистые числовые правила, общие для клиентского preview и серверной проверки. */
public final class ConstructionRules {

    public static final double MAX_PLACEMENT_DISTANCE = 6.0D;
    public static final float ROTATION_STEP_DEGREES = 15.0F;

    private ConstructionRules() {}

    public static boolean withinBuildZone(String candidateDimension, int candidateSquad,
                                          double candidateX, double candidateZ,
                                          String zoneDimension, int zoneSquad,
                                          double zoneX, double zoneZ, double radius) {
        if (!Objects.equals(candidateDimension, zoneDimension) || candidateSquad != zoneSquad) return false;
        if (!finite(candidateX, candidateZ, zoneX, zoneZ, radius) || radius < 0.0D) return false;
        double dx = candidateX - zoneX;
        double dz = candidateZ - zoneZ;
        return dx * dx + dz * dz <= radius * radius;
    }

    public static boolean withinPlacementReach(double dx, double dy, double dz) {
        if (!finite(dx, dy, dz)) return false;
        return dx * dx + dy * dy + dz * dz
                <= MAX_PLACEMENT_DISTANCE * MAX_PLACEMENT_DISTANCE;
    }

    public static float snapYaw(float yaw) {
        if (!Float.isFinite(yaw)) return 0.0F;
        float snapped = Math.round(yaw / ROTATION_STEP_DEGREES) * ROTATION_STEP_DEGREES;
        snapped %= 360.0F;
        return snapped < 0.0F ? snapped + 360.0F : snapped;
    }

    private static boolean finite(double... values) {
        for (double value : values) if (!Double.isFinite(value)) return false;
        return true;
    }
}
