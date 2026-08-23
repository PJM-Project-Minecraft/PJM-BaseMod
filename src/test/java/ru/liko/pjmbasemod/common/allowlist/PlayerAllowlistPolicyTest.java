package ru.liko.pjmbasemod.common.allowlist;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerAllowlistPolicyTest {

    @Test
    void enabledDedicatedServerRequiresMembershipButDisabledGateAndIntegratedServerDoNot() {
        UUID listed = UUID.fromString("20000000-0000-0000-0000-000000000001");
        UUID missing = UUID.fromString("20000000-0000-0000-0000-000000000002");
        PlayerAllowlistEntries entries = new PlayerAllowlistEntries();
        entries.add(listed, "Listed");

        assertTrue(PlayerAllowlistPolicy.isAllowed(true, true, entries, listed));
        assertFalse(PlayerAllowlistPolicy.isAllowed(true, true, entries, missing));
        assertTrue(PlayerAllowlistPolicy.isAllowed(true, false, entries, missing));
        assertTrue(PlayerAllowlistPolicy.isAllowed(false, true, entries, missing));
    }
}
