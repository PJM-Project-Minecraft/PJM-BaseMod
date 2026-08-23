package ru.liko.pjmbasemod.common.allowlist;

import java.util.UUID;

/** Граница применения: сессионный allowlist защищает dedicated server, но не ломает одиночный мир. */
public final class PlayerAllowlistPolicy {

    private PlayerAllowlistPolicy() {
    }

    public static boolean isAllowed(boolean dedicatedServer, PlayerAllowlistEntries entries, UUID playerId) {
        return !dedicatedServer || entries != null && entries.contains(playerId);
    }

    public static boolean isAllowed(boolean dedicatedServer, boolean enabled,
                                    PlayerAllowlistEntries entries, UUID playerId) {
        return !dedicatedServer || !enabled || entries != null && entries.contains(playerId);
    }
}
