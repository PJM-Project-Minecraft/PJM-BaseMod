package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImmersiveHealthEffectMathTest {

    @Test
    void lowHealthVignetteStartsAtFortyFivePercentAndRampsSmoothly() {
        assertEquals(0f, ImmersiveHealthEffectMath.lowHealthVignette(9f, 20f));
        assertEquals(0f, ImmersiveHealthEffectMath.lowHealthVignette(12f, 20f));
        assertTrue(ImmersiveHealthEffectMath.lowHealthVignette(5f, 20f) > 0.45f);
        assertEquals(1f, ImmersiveHealthEffectMath.lowHealthVignette(2f, 20f));
    }

    @Test
    void criticalPressureOnlyAppearsBelowTwentyFivePercent() {
        assertEquals(0f, ImmersiveHealthEffectMath.criticalPressure(5f, 20f));
        assertTrue(ImmersiveHealthEffectMath.criticalPressure(3f, 20f) > 0f);
        assertEquals(1f, ImmersiveHealthEffectMath.criticalPressure(1f, 20f));
    }

    @Test
    void damageImpulseScalesWithDamageAndIgnoresHealing() {
        assertEquals(0f, ImmersiveHealthEffectMath.damageImpulse(10f, 12f, 20f));
        assertEquals(0f, ImmersiveHealthEffectMath.damageImpulse(10f, 10f, 20f));
        assertEquals(0.52f, ImmersiveHealthEffectMath.damageImpulse(10f, 8f, 20f), 0.001f);
        assertEquals(1f, ImmersiveHealthEffectMath.damageImpulse(20f, 10f, 20f));
    }

    @Test
    void smoothingAttacksFastAndReleasesSlowlyWithoutOvershoot() {
        assertEquals(0.25f, ImmersiveHealthEffectMath.smoothTowards(0f, 1f, 0.25f, 0.08f));
        assertEquals(0.92f, ImmersiveHealthEffectMath.smoothTowards(1f, 0f, 0.25f, 0.08f));
        assertEquals(1f, ImmersiveHealthEffectMath.smoothTowards(1f, 1f, 0.25f, 0.08f));
    }

    @Test
    void heartbeatSpeedsUpAsHealthBecomesCritical() {
        assertEquals(44, ImmersiveHealthEffectMath.heartbeatDelayTicks(0.30f));
        assertEquals(31, ImmersiveHealthEffectMath.heartbeatDelayTicks(0.15f));
        assertEquals(18, ImmersiveHealthEffectMath.heartbeatDelayTicks(0f));
    }

    @Test
    void heartbeatVisualUsesAQuickBattlefieldStyleDoublePulse() {
        assertEquals(1f, ImmersiveHealthEffectMath.heartbeatPulse(-1L), 0.001f);
        assertEquals(1.28f, ImmersiveHealthEffectMath.heartbeatPulse(0L), 0.001f);
        assertEquals(1f, ImmersiveHealthEffectMath.heartbeatPulse(150L), 0.001f);
        assertTrue(ImmersiveHealthEffectMath.heartbeatPulse(170L) > 1.15f);
        assertEquals(1f, ImmersiveHealthEffectMath.heartbeatPulse(370L), 0.001f);
    }

    @Test
    void damageDirectionIsRelativeToViewAndWraps() {
        assertEquals(0f, ImmersiveHealthEffectMath.relativeDamageAngleDegrees(0f, 0d, 0d, 0d, 5d), 0.001f);
        assertEquals(90f, ImmersiveHealthEffectMath.relativeDamageAngleDegrees(0f, 0d, 0d, -5d, 0d), 0.001f);
        assertEquals(-90f, ImmersiveHealthEffectMath.relativeDamageAngleDegrees(0f, 0d, 0d, 5d, 0d), 0.001f);
        assertEquals(0f, ImmersiveHealthEffectMath.relativeDamageAngleDegrees(90f, 0d, 0d, -5d, 0d), 0.001f);
    }
}
