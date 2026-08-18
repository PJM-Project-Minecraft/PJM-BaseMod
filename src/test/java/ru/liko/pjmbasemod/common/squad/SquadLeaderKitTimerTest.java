package ru.liko.pjmbasemod.common.squad;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SquadLeaderKitTimerTest {

    @Test
    void expiresExactlyAfterTwoMinutesWithoutRequiredKit() {
        SquadLeaderKitTimer timer = new SquadLeaderKitTimer();
        UUID player = UUID.randomUUID();

        assertTrue(timer.update(player, true, 100L).active());
        assertFalse(timer.update(player, true, 100L + SquadLeaderKitTimer.GRACE_TICKS - 1L).expired());
        assertTrue(timer.update(player, true, 100L + SquadLeaderKitTimer.GRACE_TICKS).expired());
    }

    @Test
    void restoringKitCancelsExistingCountdown() {
        SquadLeaderKitTimer timer = new SquadLeaderKitTimer();
        UUID player = UUID.randomUUID();

        timer.update(player, true, 100L);
        assertFalse(timer.update(player, false, 200L).active());
        assertTrue(timer.update(player, true, 201L).active());
        assertFalse(timer.update(player, true, 201L + SquadLeaderKitTimer.GRACE_TICKS - 1L).expired());
    }
}
