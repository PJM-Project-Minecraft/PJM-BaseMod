package ru.liko.pjmbasemod.common.parkour;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VaultTimingTest {

    @Test
    void integratedServerStartsWithFullDuration() {
        assertEquals(38, VaultTiming.remainingTicks(100L, 100L, 38));
    }

    @Test
    void dedicatedServerLatencyFastForwardsAnimation() {
        assertEquals(33, VaultTiming.remainingTicks(100L, 105L, 38));
    }

    @Test
    void clockSkewCannotCollapseTheVisualAnimationToOneTick() {
        assertEquals(33, VaultTiming.remainingTicks(100L, 200L, 38));
    }
}
