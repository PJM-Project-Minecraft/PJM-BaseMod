package ru.liko.pjmbasemod.common.match;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.basezone.BaseZone;
import ru.liko.pjmbasemod.common.basezone.BaseZoneSavedData;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointManager;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointSavedData;
import ru.liko.pjmbasemod.common.logging.LogCategory;
import ru.liko.pjmbasemod.common.logging.PjmActionLogger;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Машина фаз раунда: LOBBY → STAGING → BATTLE → RESULTS → LOBBY.
 * Тикается раз в секунду из {@code PjmServerEvents.onServerTick}.
 *
 * <p>При {@code match.enabled = false} не делает ничего: захват точек остаётся под
 * ручным управлением {@code /pjm capturepoint}, мод работает как до перехода на матчи.</p>
 */
public final class MatchManager {

    private static int tickCounter;

    private MatchManager() {}

    public static void onServerTick(MinecraftServer server) {
        if (server == null || !Config.isMatchEnabled()) return;
        if (++tickCounter < 20) return; // раз в секунду: фазы меряются реальным временем
        tickCounter = 0;

        MatchSavedData data = MatchSavedData.get(server);
        long now = System.currentTimeMillis();

        switch (data.phase()) {
            case LOBBY -> tickLobby(server, data, now);
            case STAGING -> tickStaging(server, data, now);
            case BATTLE -> tickBattle(server, data, now);
            case RESULTS -> tickResults(server, data, now);
        }
    }

    // ------------------------------------------------------------------ фазы

    /**
     * Лобби ждёт три условия сразу: окно расписания, порог онлайна и собственный отсчёт.
     * Отсчёт запускается только когда первые два выполнены, и сбрасывается, если условия
     * отвалились — иначе раунд стартовал бы на опустевшем сервере.
     */
    private static void tickLobby(MinecraftServer server, MatchSavedData data, long now) {
        boolean ready = withinSchedule() && combatOnline(server) >= Config.getMatchMinPlayers();
        if (!ready) {
            if (data.phaseEndsAtMs() != 0L) data.setPhase(MatchPhase.LOBBY, 0L);
            return;
        }
        if (data.phaseEndsAtMs() == 0L) {
            data.setPhase(MatchPhase.LOBBY, now + Config.getMatchLobbySeconds() * 1000L);
            return;
        }
        if (now >= data.phaseEndsAtMs()) startRound(server, "условия лобби выполнены");
    }

    private static void tickStaging(MinecraftServer server, MatchSavedData data, long now) {
        if (now < data.phaseEndsAtMs()) return;
        data.setPhase(MatchPhase.BATTLE, now + Config.getMatchBattleMinutes() * 60_000L);
        data.markDrain(now);
        CapturePointManager.setEnabled(server, true);
        broadcast(server, "Бой начался.");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE, "матч: фаза BATTLE");
    }

    /** Тело боя (тикеты, выбывание, финал) добавляется задачей 6. */
    private static void tickBattle(MinecraftServer server, MatchSavedData data, long now) {
        // Заглушка фазы: пока только таймаут боя, чтобы цикл был замкнут и проверяем.
        if (now >= data.phaseEndsAtMs()) {
            finishRound(server, data, MatchRules.timeoutWinner(
                    pointsByTeam(server, data), data.ticketsByTeam()), "время боя вышло");
        }
    }

    private static void tickResults(MinecraftServer server, MatchSavedData data, long now) {
        if (now < data.phaseEndsAtMs()) return;
        // Сброс раунда добавляется задачей 7; пока просто возвращаемся в лобби.
        data.setPhase(MatchPhase.LOBBY, 0L);
    }

    // -------------------------------------------------------- старт и финал

    /** Старт раунда: тикеты по стартовому пулу, все на базы, фаза STAGING. */
    public static void startRound(MinecraftServer server, String reason) {
        MatchSavedData data = MatchSavedData.get(server);
        long now = System.currentTimeMillis();

        if (data.startingOwners().isEmpty()) captureStartingOwners(server, data);

        Map<String, Integer> start = new LinkedHashMap<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            start.put(team.id(), Config.getMatchStartTickets());
        }
        data.beginRound(now, start);
        data.setPhase(MatchPhase.STAGING, now + Config.getMatchStagingSeconds() * 1000L);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            teleportToOwnBase(server, player);
        }
        broadcast(server, "Подготовка к бою: " + Config.getMatchStagingSeconds() + " сек.");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: раунд начат (" + reason + ")");
    }

    /** Финал раунда: объявление победителя, фаза RESULTS. Сброс — задача 7. */
    static void finishRound(MinecraftServer server, MatchSavedData data, String winner, String reason) {
        CapturePointManager.setEnabled(server, false);
        data.setPhase(MatchPhase.RESULTS,
                System.currentTimeMillis() + Config.getMatchResultsSeconds() * 1000L);

        String announcement = winner == null
                ? "Раунд окончен (" + reason + ") — без победителя."
                : "Раунд окончен (" + reason + "). Победитель: "
                        + Teams.displayName(server, winner) + ".";
        broadcast(server, announcement);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE, "матч: " + announcement);
    }

    // ------------------------------------------------------------ помощники

    public static MatchPhase phase(MinecraftServer server) {
        if (server == null || !Config.isMatchEnabled()) return MatchPhase.LOBBY;
        return MatchSavedData.get(server).phase();
    }

    public static boolean isBattle(MinecraftServer server) {
        return Config.isMatchEnabled() && phase(server) == MatchPhase.BATTLE;
    }

    /**
     * Число удерживаемых точек по невыбывшим фракциям. Фракции без точек присутствуют
     * с нулём — иначе дренаж не увидел бы того, у кого отобрали всё.
     */
    public static Map<String, Integer> pointsByTeam(MinecraftServer server, MatchSavedData data) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            if (!data.isEliminated(team.id())) counts.put(team.id(), 0);
        }
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(server).entries()) {
            if (entry.ownerTeamId.isEmpty()) continue;
            counts.computeIfPresent(entry.ownerTeamId, (id, count) -> count + 1);
        }
        return counts;
    }

    /** Снимок текущих владельцев точек — пресет для сброса раунда (до сценариев этапа 2). */
    private static void captureStartingOwners(MinecraftServer server, MatchSavedData data) {
        Map<String, String> owners = new LinkedHashMap<>();
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(server).entries()) {
            owners.put(entry.id, entry.ownerTeamId);
        }
        data.captureStartingOwners(owners);
    }

    /** Онлайн боевых игроков всего сервера (спектейторы не в счёт). */
    private static int combatOnline(MinecraftServer server) {
        int count = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator()) continue;
            String team = Teams.resolvePlayerTeamId(player);
            if (team != null && Teams.isCombatTeam(team)) count++;
        }
        return count;
    }

    /** Пустой список окон означает «расписания нет» — раунды идут круглосуточно. */
    private static boolean withinSchedule() {
        List<Config.ScheduleWindow> windows = Config.getMatchScheduleWindows();
        if (windows.isEmpty()) return true;
        LocalTime now = LocalTime.now();
        int nowMinutes = now.getHour() * 60 + now.getMinute();
        for (Config.ScheduleWindow w : windows) {
            int start = w.startTotalMinutes();
            int end = w.endTotalMinutes();
            if (start == end) return true;
            boolean inside = start < end
                    ? nowMinutes >= start && nowMinutes < end
                    : nowMinutes >= start || nowMinutes < end;
            if (inside) return true;
        }
        return false;
    }

    /** Телепорт в центр зоны базы своей фракции; без зоны или без фракции — не трогаем. */
    private static void teleportToOwnBase(MinecraftServer server, ServerPlayer player) {
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return;
        for (BaseZone zone : BaseZoneSavedData.get(server).zones()) {
            if (!zone.isComplete() || !zone.owner().equals(team)) continue;
            ServerLevel level = levelByName(server, zone.dimension());
            if (level == null) return;
            double x = (zone.minX() + zone.maxX()) / 2.0 + 0.5;
            double z = (zone.minZ() + zone.maxZ()) / 2.0 + 0.5;
            double y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (int) Math.floor(x), (int) Math.floor(z));
            player.teleportTo(level, x, Math.max(y, zone.minY()), z, player.getYRot(), player.getXRot());
            return;
        }
    }

    private static ServerLevel levelByName(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(dimension)) return level;
        }
        return null;
    }

    private static void broadcast(MinecraftServer server, String message) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(message), false);
    }
}
