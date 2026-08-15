package ru.liko.pjmbasemod.common.session;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PlayerReconnectTrackerTest {

    @Test
    void reconnectClaimsExactPositionDimensionAndTeam() {
        PlayerReconnectTracker tracker = new PlayerReconnectTracker();
        UUID player = UUID.randomUUID();
        PlayerReconnectTracker.Snapshot snapshot = new PlayerReconnectTracker.Snapshot(
                "minecraft:the_nether", 12.5, 70.0, -4.5, 90f, 10f, "red");

        tracker.remember(player, snapshot);

        assertEquals(snapshot, tracker.claim(player));
        assertNull(tracker.claim(player));
    }

    @Test
    void roundResetInvalidatesDisconnectedPositionsAndTeams() {
        PlayerReconnectTracker tracker = new PlayerReconnectTracker();
        UUID player = UUID.randomUUID();
        tracker.remember(player, new PlayerReconnectTracker.Snapshot(
                "minecraft:overworld", 1, 64, 2, 0, 0, "blue"));

        tracker.clear();

        assertNull(tracker.claim(player));
    }
}
