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

    @Test
    void resolveDeltaAppliesDeltaWhenNoSetValue() {
        assertEquals(250, SyncQueue.resolveDelta(500, 250L, null));
    }

    @Test
    void resolveDeltaNeverGoesNegative() {
        // currentXp=100, delta=-500 -> target клампится в 0 -> дельта -100
        assertEquals(-100, SyncQueue.resolveDelta(100, -500L, null));
    }

    @Test
    void resolveDeltaClampsTargetInsteadOfOverflowingDelta() {
        int currentXp = 100;
        long hugeSetValue = 3_000_000_000L; // заведомо больше Integer.MAX_VALUE

        int delta = SyncQueue.resolveDelta(currentXp, 0L, hugeSetValue);

        assertEquals(Integer.MAX_VALUE - currentXp, delta);
        // Именно это складывает RankService.addXpDirect — переполнения быть не должно,
        // иначе (баг, который чиним) currentXp + delta уходит в минус и клампится в 0.
        assertEquals(Integer.MAX_VALUE, currentXp + delta);
    }
}
