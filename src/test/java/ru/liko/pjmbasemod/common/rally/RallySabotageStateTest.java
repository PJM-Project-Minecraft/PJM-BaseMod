package ru.liko.pjmbasemod.common.rally;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Регрессии отложенного уничтожения Rally Point. */
class RallySabotageStateTest {

    @Test
    void freshSabotageRunsForExactlyThirtySeconds() {
        UUID attacker = UUID.fromString("10000000-0000-0000-0000-000000000001");
        RallySabotageState active = RallySabotageState.fresh().start(1_000L, attacker);

        assertTrue(active.active());
        assertEquals(600L, active.remaining(1_000L));
        assertFalse(active.expired(1_599L));
        assertTrue(active.expired(1_600L));
        assertEquals(attacker, active.attackerId());
    }

    @Test
    void allyPausePreservesRemainingTimeForTheNextEnemy() {
        UUID first = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID second = UUID.fromString("20000000-0000-0000-0000-000000000002");
        RallySabotageState paused = RallySabotageState.fresh()
                .start(1_000L, first)
                .pause(1_240L);

        assertFalse(paused.active());
        assertEquals(360L, paused.remaining(5_000L));

        RallySabotageState resumed = paused.start(5_000L, second);
        assertEquals(360L, resumed.remaining(5_000L));
        assertFalse(resumed.expired(5_359L));
        assertTrue(resumed.expired(5_360L));
        assertEquals(second, resumed.attackerId());
    }
}
