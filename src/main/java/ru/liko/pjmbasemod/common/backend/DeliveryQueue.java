package ru.liko.pjmbasemod.common.backend;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Состояние игровых выдач между HTTP-планировщиком и серверным тредом.
 * Применённая выдача остаётся занятой до успешного 2xx от ACK: иначе poll,
 * пришедший между применением и подтверждением, выдал бы предмет второй раз.
 */
public final class DeliveryQueue {

    private final Set<Long> inFlight = new LinkedHashSet<>();
    private final Set<Long> acks = new LinkedHashSet<>();

    public synchronized boolean claim(long id) {
        return id > 0 && inFlight.add(id);
    }

    public synchronized void release(long id) {
        if (!acks.contains(id)) inFlight.remove(id);
    }

    public synchronized void markApplied(long id) {
        if (id > 0 && inFlight.contains(id)) acks.add(id);
    }

    /** Снимок, а не drain: при сетевом сбое ACK должен уйти снова. */
    public synchronized List<Long> pendingAcks() {
        return acks.isEmpty() ? List.of() : new ArrayList<>(acks);
    }

    /** Backend подтвердил весь переданный набор. */
    public synchronized void confirmAcks(Collection<Long> ids) {
        if (ids == null) return;
        acks.removeAll(ids);
        inFlight.removeAll(ids);
    }

    /** Сессионное состояние не переживает останов сервера; backend повторит pending. */
    public synchronized void clear() {
        acks.clear();
        inFlight.clear();
    }
}
