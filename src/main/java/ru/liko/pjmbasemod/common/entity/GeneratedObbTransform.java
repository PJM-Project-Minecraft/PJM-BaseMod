package ru.liko.pjmbasemod.common.entity;

/**
 * Переводит локальные OBB из системы координат SBW-генератора
 * в систему SBM-рендера. Кадры различаются поворотом RY(180°),
 * поэтому у центра и Euler-поворота меняются знаки X/Z.
 */
public record GeneratedObbTransform(double centerX, double centerY, double centerZ,
                                    double rotationX, double rotationY, double rotationZ) {

    public static GeneratedObbTransform fromSbw(double centerX, double centerY, double centerZ,
                                                 double rotationX, double rotationY, double rotationZ) {
        return new GeneratedObbTransform(-centerX, centerY, -centerZ,
                -rotationX, rotationY, -rotationZ);
    }
}
