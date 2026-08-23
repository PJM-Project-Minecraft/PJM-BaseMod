package ru.liko.pjmbasemod.common.allowlist;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerAllowlistStateTest {

    @Test
    void disabledStateAndMembershipSurviveSnapshotRestore() {
        UUID playerId = UUID.fromString("30000000-0000-0000-0000-000000000001");
        PlayerAllowlistState state = new PlayerAllowlistState();
        state.add(playerId, "SessionPlayer");
        state.setEnabled(false);

        PlayerAllowlistState restored = PlayerAllowlistState.restore(state.snapshot());

        assertFalse(restored.enabled());
        assertTrue(restored.contains(playerId));
    }

    @Test
    void newStateKeepsExistingAlwaysOnBehaviorUntilOperatorDisablesIt() {
        assertTrue(new PlayerAllowlistState().enabled());
    }
}
