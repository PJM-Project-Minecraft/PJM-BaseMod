package ru.liko.pjmbasemod.common.allowlist;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerAllowlistEntriesTest {

    @Test
    void membershipChangesAreIdempotentAndSortedByName() {
        PlayerAllowlistEntries entries = new PlayerAllowlistEntries();
        UUID zulu = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID alpha = UUID.fromString("00000000-0000-0000-0000-000000000002");

        assertTrue(entries.add(zulu, " Zulu "));
        assertTrue(entries.add(alpha, "alpha"));
        assertEquals("alpha", entries.snapshot().get(0).lastKnownName());
        assertEquals("Zulu", entries.snapshot().get(1).lastKnownName());

        assertFalse(entries.add(alpha, "renamed"));
        assertTrue(entries.contains(zulu));
        assertEquals("renamed", entries.snapshot().get(0).lastKnownName());
        assertTrue(entries.remove(zulu));
        assertFalse(entries.remove(zulu));
        assertFalse(entries.contains(zulu));
    }

    @Test
    void snapshotRestoresPersistentMembership() {
        UUID playerId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        PlayerAllowlistEntries source = new PlayerAllowlistEntries();
        source.add(playerId, "SessionPlayer");

        PlayerAllowlistEntries restored = new PlayerAllowlistEntries(source.snapshot());

        assertTrue(restored.contains(playerId));
        assertEquals(playerId, restored.snapshot().getFirst().playerId());
        assertEquals("SessionPlayer", restored.snapshot().getFirst().lastKnownName());
    }
}
