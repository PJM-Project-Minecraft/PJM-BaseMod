package ru.liko.pjmbasemod.common.construction;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;

/** Единые преобразования модели для preview, OBB и серверной сущности. */
public final class ConstructionPlacementGeometry {

    private ConstructionPlacementGeometry() {}

    public static AABB bounds(PlacementKind kind, Vec3 origin, float yaw) {
        return kind == PlacementKind.AMMO_PALLET
                ? RallyHitboxes.ammoPalletBounds(origin, yaw)
                : RallyHitboxes.modelBounds(origin, yaw);
    }

    public static boolean fitsWorld(net.minecraft.world.level.Level level, PlacementKind kind,
                                    Vec3 origin, float yaw) {
        return kind == PlacementKind.AMMO_PALLET
                ? RallyHitboxes.ammoPalletFits(level, origin, yaw)
                : RallyHitboxes.rallyFits(level, origin, yaw);
    }

    /** Совмещает центр опорной плоскости модели с точкой поверхности под прицелом. */
    public static Vec3 originForSurface(PlacementKind kind, Vec3 surface, float yaw) {
        AABB local = bounds(kind, Vec3.ZERO, yaw);
        Vec3 center = local.getCenter();
        double floorOffset = kind == PlacementKind.RALLY
                ? RallyHitboxes.RALLY_RENDER_OFFSET_Y
                : local.minY;
        return new Vec3(surface.x - center.x, surface.y - floorOffset, surface.z - center.z);
    }

    public static Vec3 surfaceCenter(PlacementKind kind, Vec3 origin, float yaw) {
        AABB box = bounds(kind, origin, yaw);
        double floorY = kind == PlacementKind.RALLY
                ? origin.y + RallyHitboxes.RALLY_RENDER_OFFSET_Y
                : box.minY;
        return new Vec3(box.getCenter().x, floorY, box.getCenter().z);
    }
}
