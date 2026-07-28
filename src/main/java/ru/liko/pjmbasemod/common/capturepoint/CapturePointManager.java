package ru.liko.pjmbasemod.common.capturepoint;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.alliance.Alliances;
import ru.liko.pjmbasemod.common.basezone.BaseZone;
import ru.liko.pjmbasemod.common.basezone.BaseZoneSavedData;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.CapturePointHudPacket;
import ru.liko.pjmbasemod.common.network.packet.CapturePointMapSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.CapturePointEditorActionPacket;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.tutorial.TutorialManager;
import ru.liko.pjmbasemod.common.tutorial.TutorialStep;
import ru.liko.pjmbasemod.common.warehouse.WarehousePoolCategory;
import ru.liko.pjmbasemod.common.warehouse.WarehouseSavedData;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Серверная тик-логика захвата точек. Двухфазный KoTH:
 * 1. NEUTRALIZE — если точка имеет владельца и враг получает перевес,
 *    прогресс владельца снисится 100→0.
 * 2. CAPTURE — когда прогресс достигает 0, захватывающая команда набирает 0→100.
 * При 100% точка переходит к новой команде (SECURED). Владелец внутри точки
 * поддерживает полный контроль. Ничья — заморозка (contestedFreeze) или спад.
 */
public final class CapturePointManager {

    /** Серверных тиков в минуте реального времени. */
    private static final int MINUTE_TICKS = 20 * 60;

    private static int tickCounter;
    private static int incomeTickCounter;
    private static volatile long mapSyncRevision;
    private static volatile long lastMapSyncAtMs;
    private static volatile String lastMapSyncReason = "startup";

    private CapturePointManager() {}

    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        evaluateSchedule(server);
        // Доход капает и вне окон захвата: окно решает, можно ли отнять точку,
        // а не идёт ли снабжение с удерживаемой территории (см. кампанию).
        tickIncome(server);
        if (!Config.isCapturePointsEnabled()) return;
        int interval = Math.max(1, Config.getCapturePointTickIntervalTicks());
        tickCounter++;
        if (tickCounter % interval != 0) return;

        CapturePointSavedData data = CapturePointSavedData.get(server);
        if (data.entries().isEmpty()) return;

        int requiredTicks = requiredCaptureTicks();
        int minAdvantage = Math.max(1, Config.getCapturePointMinAdvantage());
        boolean contestedFreeze = Config.isCapturePointContestedFreeze();
        int decayTicks = Math.max(1, requiredTicks / Math.max(1, Config.getCapturePointDecayTimeSeconds() * 20 / interval));

        Map<String, Integer> contestedFlags = new LinkedHashMap<>();
        boolean anyChanged = false;

        for (CapturePointSavedData.Entry entry : data.entries()) {
            // Точка, привязанная к зоне базы, из боя выключена: это стартовый плацдарм фракции.
            String baseOwner = baseZoneOwner(server, entry);
            if (baseOwner != null) {
                contestedFlags.put(entry.id, 0);
                if (forceBaseOwner(server, entry, baseOwner, requiredTicks)) anyChanged = true;
                continue;
            }
            Map<String, Integer> teamCounts = countPlayersInside(server, entry);
            int teamsInside = teamCounts.size();
            contestedFlags.put(entry.id, teamsInside);

            String leader = leader(teamCounts, minAdvantage);
            // Союзник владельца держит точку за него: дальше по коду сравнение с ownerTeamId
            // идёт по строке, поэтому подменяем лидера — иначе союзник нейтрализовал бы точку союзника.
            if (leader != null && Alliances.friendly(server, leader, entry.ownerTeamId)) {
                leader = entry.ownerTeamId;
            }
            // Последовательный захват: атакующий (не владелец) может брать точку,
            // только владея order-соседней точкой на линии фронта. Иначе — гейт.
            if (leader != null && !leader.equals(entry.ownerTeamId)
                    && Config.isCapturePointSequential() && !canAttack(server, data, entry, leader)) {
                leader = null;
            }
            boolean changed = applyTick(entry, leader, teamsInside >= 2, contestedFreeze, interval, decayTicks, requiredTicks);
            if (changed) {
                anyChanged = true;
                handleCaptureComplete(server, entry, requiredTicks);
            }
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendHud(server, player, data, requiredTicks);
        }

        if (anyChanged) {
            data.setDirty();
            broadcastMapSync(server, data, "capturepoint_data_changed");
        }
    }

    /**
     * Пассивный доход складов с удерживаемых точек: раз в {@code incomeIntervalMinutes}
     * каждая команда получает {@code incomePerPoint} очков пула {@code SUPPLY} за каждую
     * свою точку. Склад команды берётся из карты {@code capturePoints.warehouseByTeam}
     * (teamId → warehouseId, {@code /pjm capturepoint warehouse}); команда без записи
     * в карте дохода не получает.
     */
    private static void tickIncome(MinecraftServer server) {
        if (!Config.isCapturePointIncomeEnabled()) return;
        int perPoint = Config.getCapturePointIncomePerPoint();
        if (perPoint <= 0) return;
        Map<String, String> warehouseByTeam = Config.getCapturePointWarehouseByTeam();
        if (warehouseByTeam.isEmpty()) return;
        if (++incomeTickCounter < MINUTE_TICKS * Math.max(1, Config.getCapturePointIncomeIntervalMinutes())) return;
        incomeTickCounter = 0;

        Map<String, Integer> pointsOwned = new LinkedHashMap<>();
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(server).entries()) {
            if (!entry.ownerTeamId.isEmpty()) pointsOwned.merge(entry.ownerTeamId, 1, Integer::sum);
        }
        if (pointsOwned.isEmpty()) return;

        WarehouseSavedData stock = WarehouseSavedData.get(server);
        for (Map.Entry<String, Integer> owned : pointsOwned.entrySet()) {
            String warehouseId = warehouseByTeam.get(owned.getKey());
            if (warehouseId == null || warehouseId.isBlank()) continue;
            // addPoints создаёт склад, если его ещё нет — как и приёмка ящиков (WarehouseManager.depositCrate).
            stock.addPoints(warehouseId, WarehousePoolCategory.SUPPLY, owned.getValue() * perPoint);
        }
    }

    /**
     * Автопереключение {@code capturePoints.enabled} по расписанию (час:минута, серверное
     * локальное время) и/или порогу онлайна ({@code autoEnableMinPlayers}, 0 — не учитывается;
     * считается по наименьшей боевой фракции, а не по всему серверу; фракция из
     * {@code autoEnableIgnoreTeam} в подсчёте не участвует).
     * Активные условия объединяются по И: захват включён, когда все выполнены. Реагирует
     * только на смену итогового состояния — ручной {@code /pjm capturepoint enable|disable}
     * не перебивается до следующей смены условий.
     */
    private static void evaluateSchedule(MinecraftServer server) {
        List<Config.ScheduleWindow> windows = Config.isCapturePointScheduleEnabled()
                ? Config.getCapturePointScheduleWindows() : List.of();
        int minPlayers = Config.getCapturePointAutoEnableMinPlayers();
        if (windows.isEmpty() && minPlayers <= 0) return;

        boolean scheduleOk = windows.isEmpty();
        java.time.LocalTime now = java.time.LocalTime.now();
        int nowMinutes = now.getHour() * 60 + now.getMinute();
        for (Config.ScheduleWindow w : windows) {
            if (withinScheduleWindow(nowMinutes, w.startTotalMinutes(), w.endTotalMinutes())) {
                scheduleOk = true;
                break;
            }
        }
        // Порог считается по командам: нужен онлайн от minPlayers в КАЖДОЙ боевой фракции,
        // кроме исключённой (autoEnableIgnoreTeam).
        int online = Teams.minCombatOnline(server, Config.getCapturePointAutoEnableIgnoreTeam());
        boolean playersOk = minPlayers <= 0 || online >= minPlayers;
        boolean shouldBeActive = scheduleOk && playersOk;
        // Состояние хранится в конфиге, а не в памяти: иначе рестарт сервера внутри
        // окна сбрасывал бы его и автоматика перебивала бы ручной enable/disable заново.
        Boolean previous = Config.getCapturePointScheduleLastState();
        if (previous != null && previous == shouldBeActive) return;
        Config.setCapturePointScheduleLastState(shouldBeActive);
        if (Config.isCapturePointsEnabled() == shouldBeActive) return;

        setEnabled(server, shouldBeActive);
        Component title = Component.literal("Точки захвата");
        String reason;
        if (shouldBeActive) {
            reason = minPlayers > 0 && windows.isEmpty()
                    ? "Захват включён: в каждой фракции онлайн " + online + "/" + minPlayers
                    : "Захват включён по расписанию";
        } else {
            reason = !playersOk
                    ? "Захват выключен: недостаточно игроков в фракции (" + online + "/" + minPlayers + ")"
                    : "Захват выключен по расписанию";
        }
        PjmNetworking.sendToAll(server, new NotificationPacket(title, Component.literal(reason), shouldBeActive ? 0x4CAF50 : 0x9B9B9B, 4000));
    }

    /** @param nowMinutes, startMinutes, endMinutes — минуты от полуночи (0-1439). */
    private static boolean withinScheduleWindow(int nowMinutes, int startMinutes, int endMinutes) {
        if (startMinutes == endMinutes) return true;
        if (startMinutes < endMinutes) return nowMinutes >= startMinutes && nowMinutes < endMinutes;
        return nowMinutes >= startMinutes || nowMinutes < endMinutes;
    }

    /**
     * Вкл/выкл всей подсистемы захвата (команда или расписание). При выключении разом
     * очищает HUD у всех игроков — иначе тик-цикл встаёт и последний HUD-пакет
     * «зависает» у игрока, стоявшего в точке (см. {@link #onServerTick}). Также сразу
     * пушит карту: при выключении — пустую (иначе оверлей JourneyMap держит устаревшие
     * точки), при включении — актуальные точки (иначе они появятся лишь на первом
     * изменившемся тике).
     */
    public static void setEnabled(MinecraftServer server, boolean enabled) {
        if (Config.isCapturePointsEnabled() == enabled) return;
        Config.setCapturePointsEnabled(enabled);
        if (server == null) return;
        if (enabled) {
            broadcastMapSync(server, CapturePointSavedData.get(server), "enabled");
        } else {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                PjmNetworking.sendToPlayer(player, CapturePointHudPacket.empty());
            }
            PjmNetworking.sendToAll(server, new CapturePointMapSyncPacket(List.of(), false));
            mapSyncRevision++;
            lastMapSyncAtMs = System.currentTimeMillis();
            lastMapSyncReason = "disabled";
        }
    }

    public static void sendInitialSync(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        if (!Config.isCapturePointsEnabled()) return;
        CapturePointSavedData data = CapturePointSavedData.get(player.getServer());
        broadcastMapSync(player.getServer(), data, "player_login");
    }

    public static void broadcastMapSync(MinecraftServer server, CapturePointSavedData data) {
        broadcastMapSync(server, data, "manual");
    }

    public static void broadcastMapSync(MinecraftServer server, CapturePointSavedData data, String reason) {
        int requiredTicks = requiredCaptureTicks();
        List<CapturePoint> points = data.snapshots(requiredTicks, null);
        PjmNetworking.sendToAll(server, new CapturePointMapSyncPacket(points, Config.isCapturePointSequential()));
        mapSyncRevision++;
        lastMapSyncAtMs = System.currentTimeMillis();
        lastMapSyncReason = reason;
    }

    private static int requiredCaptureTicks() {
        return Math.max(1, Config.getCapturePointCaptureTimeSeconds() * 20);
    }

    private static Map<String, Integer> countPlayersInside(MinecraftServer server, CapturePointSavedData.Entry entry) {
        Map<String, Integer> counts = new HashMap<>();
        if (entry.vertices.size() < 3) return counts;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isAlive() || player.isSpectator() || player.isCreative()) continue;
            if (!entry.dimension.equals(player.serverLevel().dimension().location().toString())) continue;
            String teamId = Teams.resolvePlayerTeamId(player);
            if (teamId == null || teamId.isBlank()) continue;
            Vec3 pos = player.position();
            if (CapturePoint.contains(entry.vertices, (int) Math.floor(pos.x), (int) Math.floor(pos.z))) {
                counts.merge(teamId, 1, Integer::sum);
                // Шаг обучения «постой в зоне точки» — засчитываем по тому же факту, что и счётчик захвата.
                TutorialManager.complete(player, TutorialStep.CAPTURE);
            }
        }
        return counts;
    }

    /**
     * Гейт последовательного захвата: команда может брать {@code target}, только владея
     * соседней точкой цепочки. Соседство — граф явных связей {@code links} (редактор карты,
     * работает при любом числе фракций: для трёх — Y-топология); если у точки связей нет,
     * fallback на устаревшую линейную цепочку по order. Базы (концы веток) заранее
     * назначаются через {@code /pjm capturepoint setowner} — так цепочка стартует.
     * Точка без связей и без строгих order-соседей — без гейта (обычный KoTH).
     * ponytail: naive O(n) на точку, O(n²) на тик — точек единицы, не оптимизирую.
     */
    private static boolean canAttack(MinecraftServer server, CapturePointSavedData data,
                                     CapturePointSavedData.Entry target, String team) {
        // Плацдарм на зоне базы не отбирается никем: тик его вообще не считает, здесь —
        // чтобы HUD честно рисовал замок вместо «можно брать».
        if (baseZoneOwner(server, target) != null) return false;
        // Сторона без единой точки в измерении гейтом не связана: соседа-плацдарма у неё
        // нет по определению, и цепочка стала бы односторонней — потеряв базу (или не получив
        // её при разметке/вайпе), фракция уже никогда не смогла бы атаковать в ответ.
        if (!ownsAnyPoint(server, data, target.dimension, team)) return true;
        if (!target.links.isEmpty()) {
            for (String linkId : target.links) {
                CapturePointSavedData.Entry neighbor = data.entry(linkId);
                if (neighbor != null && Alliances.friendly(server, team, neighbor.ownerTeamId)) return true;
            }
            return false;
        }
        CapturePointSavedData.Entry prev = null, next = null;
        for (CapturePointSavedData.Entry e : data.entries()) {
            if (e == target || !e.dimension.equals(target.dimension)) continue;
            if (e.order < target.order && (prev == null || e.order > prev.order)) prev = e;
            if (e.order > target.order && (next == null || e.order < next.order)) next = e;
        }
        if (prev == null && next == null) return true;
        // Точка союзника на линии открывает цепочку так же, как своя.
        return (prev != null && Alliances.friendly(server, team, prev.ownerTeamId))
                || (next != null && Alliances.friendly(server, team, next.ownerTeamId));
    }

    /**
     * Команда-владелец плацдарма: точка привязана к зоне базы ({@code /pjm capturepoint} →
     * ПКМ по точке на карте мира → «Зона базы»), зона существует и у неё назначен владелец.
     * Иначе {@code null} — точка играет по обычным правилам. Владелец берётся у зоны, а не
     * хранится в точке: у базы он один и меняется командой {@code /pjm basezone owner}.
     */
    @Nullable
    private static String baseZoneOwner(MinecraftServer server, CapturePointSavedData.Entry entry) {
        if (entry.baseZone.isBlank()) return null;
        BaseZone zone = BaseZoneSavedData.get(server).zone(entry.baseZone);
        if (zone == null || zone.owner().isBlank()) return null;
        return Teams.normalize(zone.owner());
    }

    /** Приводит плацдарм к владельцу зоны и полному контролю. true — состояние изменилось. */
    private static boolean forceBaseOwner(MinecraftServer server, CapturePointSavedData.Entry entry,
                                          String owner, int requiredTicks) {
        if (owner.equals(entry.ownerTeamId) && entry.captureTeamId.isEmpty()
                && entry.progressTicks >= requiredTicks) {
            return false;
        }
        entry.ownerTeamId = owner;
        entry.ownerColor = Teams.color(server, owner);
        entry.captureTeamId = "";
        entry.progressTicks = requiredTicks;
        return true;
    }

    /** Есть ли у стороны (фракция + союзник) хоть одна точка в измерении. */
    private static boolean ownsAnyPoint(MinecraftServer server, CapturePointSavedData data,
                                        String dimension, String team) {
        for (CapturePointSavedData.Entry e : data.entries()) {
            if (e.dimension.equals(dimension) && Alliances.friendly(server, team, e.ownerTeamId)) return true;
        }
        return false;
    }

    @Nullable
    private static String leader(Map<String, Integer> counts, int minAdvantage) {
        if (counts.isEmpty()) return null;
        String bestTeam = null;
        int bestCount = 0;
        int secondCount = 0;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() > bestCount) {
                secondCount = bestCount;
                bestCount = e.getValue();
                bestTeam = e.getKey();
            } else if (e.getValue() > secondCount) {
                secondCount = e.getValue();
            }
        }
        if (bestTeam == null || bestCount == 0) return null;
        if (bestCount - secondCount < minAdvantage) return null;
        return bestTeam;
    }

    private static boolean applyTick(CapturePointSavedData.Entry entry, String leader, boolean contested,
                                     boolean contestedFreeze, int interval, int decayTicks, int requiredTicks) {
        boolean ownerPresent = leader != null && leader.equals(entry.ownerTeamId);

        if (leader == null) {
            if (contested && contestedFreeze) return false;
            if (entry.progressTicks > 0) {
                entry.progressTicks = Math.max(0, entry.progressTicks - decayTicks);
                if (entry.progressTicks == 0) entry.captureTeamId = "";
                return true;
            }
            if (!entry.captureTeamId.isEmpty()) {
                entry.captureTeamId = "";
                return true;
            }
            return false;
        }

        if (ownerPresent) {
            if (entry.progressTicks != requiredTicks || !entry.captureTeamId.isEmpty()) {
                entry.progressTicks = requiredTicks;
                entry.captureTeamId = "";
                return true;
            }
            return false;
        }

        entry.captureTeamId = leader;

        if (entry.ownerTeamId.isEmpty()) {
            entry.progressTicks = Math.min(requiredTicks, entry.progressTicks + interval);
            return true;
        }

        // Кламп: setowner сеет progressTicks = Integer.MAX_VALUE («полный контроль»),
        // без клампа нейтрализация такой точки заняла бы 2^31 тиков.
        entry.progressTicks = Math.max(0, Math.min(entry.progressTicks, requiredTicks) - interval);
        if (entry.progressTicks == 0) {
            entry.ownerTeamId = "";
            entry.ownerColor = 0x9B9B9B;
            entry.progressTicks = Math.min(requiredTicks, entry.progressTicks + interval);
        }
        return true;
    }

    private static void handleCaptureComplete(MinecraftServer server, CapturePointSavedData.Entry entry, int requiredTicks) {
        if (entry.ownerTeamId.isEmpty() && entry.progressTicks >= requiredTicks && !entry.captureTeamId.isEmpty()) {
            entry.ownerTeamId = entry.captureTeamId;
            entry.ownerColor = Teams.color(server, entry.ownerTeamId);
            entry.captureTeamId = "";
            entry.progressTicks = requiredTicks;
            // Точка достаётся стороне целиком: у фракции в союзе это «Союз A + B».
            String teamName = Alliances.sideName(server, entry.ownerTeamId);
            int color = Teams.color(server, entry.ownerTeamId);
            Component title = Component.literal("Точка захвата");
            Component subtitle = Component.literal(entry.displayName + " → " + teamName);
            PjmNetworking.sendToAll(server, new NotificationPacket(title, subtitle, color, 4000));
            ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                    ru.liko.pjmbasemod.common.logging.LogCategory.CAPTURE,
                    String.format("точка «%s» захвачена командой %s (%s)", entry.displayName, entry.ownerTeamId, entry.dimension));
            RankService.rewardCapturePoint(server, entry.id, entry.dimension, entry.vertices, entry.ownerTeamId);
            ru.liko.pjmbasemod.common.faction.FactionOrderManager.onPointCaptured(server, entry.id, entry.ownerTeamId);
        }
    }

    private static void sendHud(MinecraftServer server, ServerPlayer player, CapturePointSavedData data, int requiredTicks) {
        if (player.isSpectator() || player.isCreative()) {
            PjmNetworking.sendToPlayer(player, CapturePointHudPacket.empty());
            return;
        }
        String dim = player.serverLevel().dimension().location().toString();
        Vec3 pos = player.position();
        int blockX = (int) Math.floor(pos.x);
        int blockZ = (int) Math.floor(pos.z);
        CapturePointSavedData.Entry inside = null;
        for (CapturePointSavedData.Entry entry : data.entries()) {
            if (!entry.dimension.equals(dim) || entry.vertices.size() < 3) continue;
            if (CapturePoint.contains(entry.vertices, blockX, blockZ)) {
                inside = entry;
                break;
            }
        }
        if (inside == null) {
            PjmNetworking.sendToPlayer(player, CapturePointHudPacket.empty());
            return;
        }
        boolean neutralizing = !inside.ownerTeamId.isEmpty() && !inside.captureTeamId.isEmpty();
        boolean capturing = inside.ownerTeamId.isEmpty() && !inside.captureTeamId.isEmpty();
        int percent = requiredTicks <= 0 ? (inside.ownerTeamId.isEmpty() ? 0 : 100)
                : Math.max(0, Math.min(100, inside.progressTicks * 100 / requiredTicks));
        String playerTeam = Teams.resolvePlayerTeamId(player);
        boolean locked = Config.isCapturePointSequential() && playerTeam != null
                && !Alliances.friendly(server, playerTeam, inside.ownerTeamId)
                && !canAttack(server, data, inside, playerTeam);
        PjmNetworking.sendToPlayer(player, new CapturePointHudPacket(
                inside.id, inside.displayName,
                Teams.displayName(server, inside.ownerTeamId), Teams.color(server, inside.ownerTeamId),
                Teams.displayName(server, inside.captureTeamId), Teams.color(server, inside.captureTeamId),
                percent, neutralizing, capturing, locked));
    }

    /** Обработка действия редактора точек захвата (C→S пакет, OP-only). */
    public static void handleEditorAction(CapturePointEditorActionPacket packet, ServerPlayer player) {
        if (player == null || !player.hasPermissions(2)) return;
        MinecraftServer server = player.getServer();
        if (server == null) return;
        CapturePointSavedData data = CapturePointSavedData.get(server);
        switch (packet.action()) {
            case ADD -> data.addPoint(packet.pointId(), packet.displayName(), packet.dimension());
            case REMOVE -> data.removePoint(packet.pointId());
            case UPDATE_VERTICES -> data.updateVertices(packet.pointId(), packet.vertices());
            case UPDATE_DISPLAY_NAME -> data.updateDisplayName(packet.pointId(), packet.displayName());
            case SET_OWNER -> data.setOwner(packet.pointId(), packet.ownerTeamId());
            case SET_ORDER -> data.setOrder(packet.pointId(), packet.order());
            case TOGGLE_LINK -> data.toggleLink(packet.pointId(), packet.linkTargetId());
            // Имя зоны едет в linkTargetId — отдельное поле в пакете ради одной строки не заводим.
            case SET_BASE_ZONE -> data.setBaseZone(packet.pointId(), packet.linkTargetId());
        }
        broadcastMapSync(server, data, "editor_action");
    }
}
