package ru.liko.pjmbasemod.common.backend;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeliveryQueueTest {

    @Test
    void appliedDeliveryStaysClaimedUntilBackendAcceptsAck() {
        DeliveryQueue queue = new DeliveryQueue();
        assertTrue(queue.claim(7L));
        queue.markApplied(7L);

        assertEquals(List.of(7L), queue.pendingAcks());
        assertFalse(queue.claim(7L), "выданное, но не подтверждённое нельзя применить повторно");

        queue.confirmAcks(List.of(7L));
        assertTrue(queue.pendingAcks().isEmpty());
        assertTrue(queue.claim(7L), "после 2xx ACK backend уже не вернёт эту выдачу");
    }

    @Test
    void failedApplicationCanBeRetried() {
        DeliveryQueue queue = new DeliveryQueue();
        assertTrue(queue.claim(11L));
        queue.release(11L);
        assertTrue(queue.claim(11L));
    }

    @Test
    void failedAckKeepsPendingAndClaimed() {
        DeliveryQueue queue = new DeliveryQueue();
        queue.claim(15L);
        queue.markApplied(15L);

        // Отсутствие confirmAcks моделирует сетевой сбой ACK.
        assertEquals(List.of(15L), queue.pendingAcks());
        assertFalse(queue.claim(15L));
    }

    @Test
    void stopClearsSessionStateSoBackendCanRetryAfterRestart() {
        DeliveryQueue queue = new DeliveryQueue();
        queue.claim(21L);
        queue.markApplied(21L);
        queue.clear();

        assertTrue(queue.pendingAcks().isEmpty());
        assertTrue(queue.claim(21L));
    }
}
