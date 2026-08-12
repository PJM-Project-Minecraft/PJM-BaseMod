package ru.liko.pjmbasemod.common.maprestore;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FirstWriteJournalTest {

    @Test
    void keepsOnlyTheFirstStateOfPosition() {
        FirstWriteJournal<Long, String> journal = new FirstWriteJournal<>();

        assertTrue(journal.record(42L, "stone"));
        assertFalse(journal.record(42L, "air"));

        Map.Entry<Long, String> entry = journal.removeFirst();
        assertEquals(42L, entry.getKey());
        assertEquals("stone", entry.getValue());
        assertTrue(journal.isEmpty());
    }

    @Test
    void restoresEntriesInTheOrderTheyWereRecorded() {
        FirstWriteJournal<Integer, String> journal = new FirstWriteJournal<>();
        journal.record(2, "second");
        journal.record(1, "first");

        assertEquals(2, journal.removeFirst().getKey());
        assertEquals(1, journal.removeFirst().getKey());
    }

    @Test
    void inspectingTheNextEntryDoesNotRemoveIt() {
        FirstWriteJournal<Integer, String> journal = new FirstWriteJournal<>();
        journal.record(1, "stone");

        assertEquals("stone", journal.first().getValue());
        assertEquals(1, journal.size());
        assertEquals("stone", journal.removeFirst().getValue());
    }
}
