package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HealthBarMathTest {

    @Test
    void ratioIsClampedToHealthBounds() {
        assertEquals(1.0F, HealthBarMath.ratio(25.0F, 20.0F));
        assertEquals(0.0F, HealthBarMath.ratio(-2.0F, 20.0F));
        assertEquals(0.0F, HealthBarMath.ratio(5.0F, 0.0F));
    }

    @Test
    void segmentsRepresentCurrentHealth() {
        assertEquals(10, HealthBarMath.filledSegments(20.0F, 20.0F, 10));
        assertEquals(5, HealthBarMath.filledSegments(10.0F, 20.0F, 10));
        assertEquals(0, HealthBarMath.filledSegments(0.0F, 20.0F, 10));
    }
}
