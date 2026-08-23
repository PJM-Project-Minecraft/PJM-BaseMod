package ru.liko.pjmbasemod.common.allowlist;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerAllowlistCommandActionsTest {

    @Test
    void commandTreeUsesPjmWhitelistLiteral() {
        assertEquals("whitelist", PlayerAllowlistCommandActions.ROOT_LITERAL);
    }

    @Test
    void offStatusAndOnExposePersistentGateStateWithoutStatusMutatingIt() {
        PlayerAllowlistState state = new PlayerAllowlistState();

        PlayerAllowlistCommandActions.Result disabled = PlayerAllowlistCommandActions.execute(
                state, PlayerAllowlistCommandActions.Action.OFF);
        PlayerAllowlistCommandActions.Result status = PlayerAllowlistCommandActions.execute(
                state, PlayerAllowlistCommandActions.Action.STATUS);
        PlayerAllowlistCommandActions.Result enabled = PlayerAllowlistCommandActions.execute(
                state, PlayerAllowlistCommandActions.Action.ON);

        assertFalse(disabled.enabled());
        assertTrue(disabled.changed());
        assertFalse(status.enabled());
        assertFalse(status.changed());
        assertTrue(enabled.enabled());
        assertTrue(enabled.changed());
    }
}
