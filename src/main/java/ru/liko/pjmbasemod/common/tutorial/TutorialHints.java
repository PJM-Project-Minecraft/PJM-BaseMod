package ru.liko.pjmbasemod.common.tutorial;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;

/**
 * Одноразовые контекстные подсказки: каждая показывается игроку ровно один раз за всё время.
 * Работают независимо от обучающей цепочки — их видит и тот, кто обучение пропустил, и тот,
 * кто прошёл его в прошлом сезоне.
 *
 * <p>Триггеры висят на местах, где нужная проверка уже выполняется, — новых обходов мира
 * и новых тиков подсистема не добавляет.</p>
 */
public final class TutorialHints {

    private static final int COLOR = 0xE0A030;
    private static final long DURATION_MS = 7_000L;

    /** Бит в маске {@code TutorialSavedData} менять нельзя: он записан в сейвах игроков. */
    public enum Hint {
        ENEMY_BASE(0, "enemy_base"),
        RESPAWN_RADIO(1, "respawn_radio"),
        WAREHOUSE_POINTS(2, "warehouse_points"),
        WEAPON_LIMIT(3, "weapon_limit"),
        FACTION_ORDER(4, "faction_order");

        private final int bit;
        private final String id;

        Hint(int bit, String id) {
            this.bit = bit;
            this.id = id;
        }

        String titleKey() { return "gui.pjmbasemod.tutorial.hint." + id + ".title"; }

        String textKey() { return "gui.pjmbasemod.tutorial.hint." + id + ".text"; }
    }

    private TutorialHints() {}

    /** Показывает подсказку, если игрок её ещё не видел. Повторные вызовы бесплатны. */
    public static void show(ServerPlayer player, Hint hint) {
        if (!Config.isTutorialHintsEnabled() || player == null || hint == null) return;
        if (player.getServer() == null) return;
        if (!TutorialSavedData.get(player.getServer()).markHint(player.getUUID(), hint.bit)) return;
        PjmNetworking.sendToPlayer(player, new NotificationPacket(
                Component.translatable(hint.titleKey()),
                Component.translatable(hint.textKey()),
                COLOR, DURATION_MS));
    }
}
