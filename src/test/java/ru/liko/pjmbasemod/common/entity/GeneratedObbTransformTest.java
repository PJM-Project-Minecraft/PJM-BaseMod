package ru.liko.pjmbasemod.common.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Генератор SBW и SBM-рендер используют разные направления X/Z. */
class GeneratedObbTransformTest {

    @Test
    void convertsRealGeneratedCubeFromSbwFrameToSbmFrame() {
        GeneratedObbTransform converted = GeneratedObbTransform.fromSbw(
                0.209239D, 0.21875D, -0.080114D,
                -2.575941D, -90.217834D, 9.665792D);

        // Литералы выведены из матриц SBM: переход между кадрами — RY(180°).
        assertEquals(-0.209239D, converted.centerX(), 1.0E-9D);
        assertEquals(0.21875D, converted.centerY(), 1.0E-9D);
        assertEquals(0.080114D, converted.centerZ(), 1.0E-9D);
        assertEquals(2.575941D, converted.rotationX(), 1.0E-9D);
        assertEquals(-90.217834D, converted.rotationY(), 1.0E-9D);
        assertEquals(-9.665792D, converted.rotationZ(), 1.0E-9D);
    }
}
