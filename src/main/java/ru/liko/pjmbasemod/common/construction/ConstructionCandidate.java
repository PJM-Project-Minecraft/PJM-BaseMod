package ru.liko.pjmbasemod.common.construction;

import net.minecraft.world.phys.Vec3;

/** Неизменяемый кандидат, который одинаково проверяют client-preview и сервер. */
public record ConstructionCandidate(PlacementKind kind, Vec3 origin, float yaw) {

    public ConstructionCandidate normalized() {
        return new ConstructionCandidate(kind, origin, ConstructionRules.snapYaw(yaw));
    }
}
