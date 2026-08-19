package ru.liko.pjmbasemod.common.entity;

import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Точные составные хитбоксы точки сбора.
 *
 * <p>Модель состоит не из одного монолитного куба: две раскладные секции, центральный
 * модуль, стойка и антенна. Здесь они описаны отдельными OBB в локальных координатах
 * модели (16 пикселей = 1 блок), а затем поворачиваются вместе с ралли. Маленький
 * ванильный AABB сущности остаётся только служебным — он не определяет попадание.</p>
 */
public final class RallyHitboxes {

    private static final Part[] PARTS = {
            // Две нижние раскладные секции / опоры.
            new Part(-0.58D, 0.34D, 0.02D, 0.40D, 0.34D, 0.80D),
            new Part( 0.58D, 0.34D, 0.02D, 0.40D, 0.34D, 0.80D),
            // Верхние корпуса секций.
            new Part(-0.58D, 1.02D, 0.02D, 0.38D, 0.40D, 0.74D),
            new Part( 0.58D, 1.02D, 0.02D, 0.38D, 0.40D, 0.74D),
            // Центральный блок управления и его верхняя площадка.
            new Part(0.00D, 1.38D, 0.04D, 0.38D, 0.24D, 0.46D),
            new Part(0.00D, 1.76D, 0.04D, 0.18D, 0.24D, 0.22D),
            // Узкая антенна — по ней тоже можно попасть, но её нельзя превратить
            // в невидимую широкую стену.
            new Part(0.00D, 2.22D, 0.04D, 0.07D, 0.38D, 0.07D)
    };

    private RallyHitboxes() {
    }

    /** Ближайшая точка входа отрезка в один из OBB модели, либо {@code null}. */
    @Nullable
    public static Vec3 raycast(RallyEntity rally, Vec3 from, Vec3 to) {
        double radians = Math.toRadians(rally.getYRot());
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        Vec3 localFrom = toLocal(rally.position(), from, cos, sin);
        Vec3 localTo = toLocal(rally.position(), to, cos, sin);

        double nearestT = Double.POSITIVE_INFINITY;
        for (Part part : PARTS) {
            double t = part.intersectionT(localFrom, localTo);
            if (t >= 0.0D && t < nearestT) nearestT = t;
        }
        return Double.isFinite(nearestT) ? from.lerp(to, nearestT) : null;
    }

    /** Обратный поворот мира в координаты модели; впереди модели всегда направление yaw. */
    private static Vec3 toLocal(Vec3 origin, Vec3 point, double cos, double sin) {
        double x = point.x - origin.x;
        double z = point.z - origin.z;
        return new Vec3(cos * x + sin * z, point.y - origin.y, -sin * x + cos * z);
    }

    private record Part(double x, double y, double z, double halfX, double halfY, double halfZ) {
        /** Slab-тест: параметр точки входа [0..1], -1 — отрезок прошёл мимо. */
        double intersectionT(Vec3 from, Vec3 to) {
            double[] origin = {from.x - x, from.y - y, from.z - z};
            double[] direction = {to.x - from.x, to.y - from.y, to.z - from.z};
            double[] extent = {halfX, halfY, halfZ};
            double min = 0.0D;
            double max = 1.0D;

            for (int axis = 0; axis < 3; axis++) {
                if (Math.abs(direction[axis]) < 1.0E-7D) {
                    if (origin[axis] < -extent[axis] || origin[axis] > extent[axis]) return -1.0D;
                    continue;
                }
                double near = (-extent[axis] - origin[axis]) / direction[axis];
                double far = (extent[axis] - origin[axis]) / direction[axis];
                if (near > far) {
                    double swap = near;
                    near = far;
                    far = swap;
                }
                min = Math.max(min, near);
                max = Math.min(max, far);
                if (min > max) return -1.0D;
            }
            return min;
        }
    }
}
