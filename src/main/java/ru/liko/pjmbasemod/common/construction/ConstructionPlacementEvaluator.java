package ru.liko.pjmbasemod.common.construction;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/** Проверка состояния мира, одинаковая на клиенте и сервере. */
public final class ConstructionPlacementEvaluator {

    private ConstructionPlacementEvaluator() {}

    public static PlacementFailure evaluateWorld(Level level, PlacementKind kind, Vec3 origin,
                                                 float yaw, @Nullable Entity ignored) {
        if (level == null || kind == null || origin == null
                || !Double.isFinite(origin.x) || !Double.isFinite(origin.y) || !Double.isFinite(origin.z)
                || !Float.isFinite(yaw)) return PlacementFailure.BLOCKED;

        AABB bounds = ConstructionPlacementGeometry.bounds(kind, origin, yaw);
        BlockPos min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        BlockPos max = BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ);
        if (!level.getWorldBorder().isWithinBounds(min) || !level.getWorldBorder().isWithinBounds(max)) {
            return PlacementFailure.OUTSIDE_WORLD_BORDER;
        }

        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (!level.getFluidState(pos).isEmpty()) return PlacementFailure.FLUID;
        }
        if (!ConstructionPlacementGeometry.fitsWorld(level, kind, origin, yaw)) {
            return PlacementFailure.BLOCKED;
        }

        AABB entityBounds = bounds.deflate(1.0E-3D);
        if (!level.getEntities(ignored, entityBounds,
                entity -> !entity.isRemoved() && entity.isAlive() && entity.isPickable()).isEmpty()) {
            return PlacementFailure.ENTITY_BLOCKED;
        }

        Vec3 support = ConstructionPlacementGeometry.surfaceCenter(kind, origin, yaw);
        if (!hasStableSupport(level, bounds, support.y)) return PlacementFailure.NO_SURFACE;
        return PlacementFailure.NONE;
    }

    /** Центр и четыре внутренние точки опоры не дают модели висеть над краем или ступенью. */
    private static boolean hasStableSupport(Level level, AABB bounds, double floorY) {
        double insetX = Math.min(0.18D, Math.max(0.02D, bounds.getXsize() * 0.12D));
        double insetZ = Math.min(0.18D, Math.max(0.02D, bounds.getZsize() * 0.12D));
        double[] xs = {bounds.getCenter().x, bounds.minX + insetX, bounds.maxX - insetX};
        double[] zs = {bounds.getCenter().z, bounds.minZ + insetZ, bounds.maxZ - insetZ};
        int[][] samples = {{0, 0}, {1, 1}, {1, 2}, {2, 1}, {2, 2}};
        for (int[] sample : samples) {
            if (!isSupportedAt(level, xs[sample[0]], floorY, zs[sample[1]])) return false;
        }
        return true;
    }

    private static boolean isSupportedAt(Level level, double x, double floorY, double z) {
        BlockPos supportPos = BlockPos.containing(x, floorY - 1.0E-3D, z);
        BlockState supportState = level.getBlockState(supportPos);
        VoxelShape supportShape = supportState.getCollisionShape(level, supportPos);
        return !supportShape.isEmpty()
                && supportState.isFaceSturdy(level, supportPos, Direction.UP)
                && supportPos.getY() + supportShape.max(Direction.Axis.Y) >= floorY - 0.02D;
    }
}
