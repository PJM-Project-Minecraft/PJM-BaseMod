package ru.liko.pjmbasemod.common.session;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Одноразовые снимки игроков между logout и следующим login.
 * Не персистентен: ваниль сама хранит позицию между рестартами; этот слой
 * защищает её от тиковых lobby/match-телепортов при переподключении.
 */
public final class PlayerReconnectTracker {

    private final Map<UUID, Snapshot> snapshots = new HashMap<>();

    public void remember(UUID playerId, Snapshot snapshot) {
        if (playerId != null && snapshot != null) snapshots.put(playerId, snapshot);
    }

    /** Забирает снимок ровно один раз. */
    @Nullable
    public Snapshot claim(UUID playerId) {
        return playerId == null ? null : snapshots.remove(playerId);
    }

    public void forget(UUID playerId) {
        if (playerId != null) snapshots.remove(playerId);
    }

    public void clear() {
        snapshots.clear();
    }

    public record Snapshot(String dimension, double x, double y, double z,
                           float yaw, float pitch, String teamId) {
        public Snapshot {
            dimension = dimension == null ? "" : dimension;
            teamId = teamId == null ? "" : teamId;
        }
    }
}
