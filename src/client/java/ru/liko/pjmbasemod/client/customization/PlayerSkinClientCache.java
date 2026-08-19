package ru.liko.pjmbasemod.client.customization;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Клиентский кэш скинов игроков для рендера (UUID → skinId).
 *
 * <p>Пишется клиентским обработчиком пакетов и читается клиентскими mixin-классами. На
 * dedicated-сервере этот класс отсутствует.</p>
 */
public final class PlayerSkinClientCache {

    private static final Map<UUID, String> SKINS = new ConcurrentHashMap<>();

    private PlayerSkinClientCache() {
    }

    public static void put(UUID playerId, String skinId) {
        if (playerId == null) return;
        if (skinId == null || skinId.isBlank()) {
            SKINS.remove(playerId);
            return;
        }
        SKINS.put(playerId, skinId);
    }

    @Nullable
    public static String get(UUID playerId) {
        return playerId == null ? null : SKINS.get(playerId);
    }

    public static void remove(UUID playerId) {
        if (playerId != null) SKINS.remove(playerId);
    }
}
