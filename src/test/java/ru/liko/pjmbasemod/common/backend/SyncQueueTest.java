package ru.liko.pjmbasemod.common.backend;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyncQueueTest {

    @Test
    void drainReturnsMarkedAndClears() {
        SyncQueue queue = new SyncQueue();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        queue.markDirty(a);
        queue.markDirty(b);
        queue.markDirty(a); // дубль не должен удваивать работу

        Set<UUID> drained = queue.drainDirty();
        assertEquals(Set.of(a, b), drained);
        assertTrue(queue.drainDirty().isEmpty(), "повторный drain обязан быть пустым");
    }

    @Test
    void restoreReturnsIdsAfterFailedSend() {
        SyncQueue queue = new SyncQueue();
        UUID a = UUID.randomUUID();
        queue.markDirty(a);
        Set<UUID> drained = queue.drainDirty();

        queue.restoreDirty(drained);
        assertEquals(Set.of(a), queue.drainDirty(), "сбой отправки не должен терять игрока");
    }

    @Test
    void restoreKeepsNewerMarks() {
        SyncQueue queue = new SyncQueue();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        queue.markDirty(a);
        Set<UUID> inFlight = queue.drainDirty();
        // Пока отправка шла, изменился другой игрок.
        queue.markDirty(b);
        queue.restoreDirty(inFlight);

        assertEquals(Set.of(a, b), queue.drainDirty());
    }

    @Test
    void acksDrainOnce() {
        SyncQueue queue = new SyncQueue();
        queue.markApplied(5L);
        queue.markApplied(7L);

        assertEquals(List.of(5L, 7L), queue.drainAcks());
        assertTrue(queue.drainAcks().isEmpty());
    }

    @Test
    void resolveXpPrefersSetValueOverDelta() {
        assertEquals(1000L, SyncQueue.resolveXp(500L, 250L, 1000L));
    }

    @Test
    void resolveXpAppliesDeltaWhenNoSetValue() {
        assertEquals(750L, SyncQueue.resolveXp(500L, 250L, null));
    }

    @Test
    void resolveXpNeverGoesNegative() {
        assertEquals(0L, SyncQueue.resolveXp(100L, -500L, null));
        assertEquals(0L, SyncQueue.resolveXp(100L, 0L, -20L));
    }
}
