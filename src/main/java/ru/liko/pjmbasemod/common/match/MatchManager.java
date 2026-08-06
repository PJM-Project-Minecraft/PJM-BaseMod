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
import ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket;
import ru.liko.pjmbasemod.common.rank.RankSavedData;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Машина фаз раунда: LOBBY → STAGING → BATTLE → RESULTS → LOBBY.
 * Вызывается каждый серверный тик из {@code PjmServerEvents.onServerTick}, но работает на двух
 * частотах: переходы фаз меряются реальным временем и проверяются раз в секунду, а дренаж и
 * проверка последнего выжившего — каждый тик. Так сделано сознательно: раунд фиксированной
 * длины не должен зависеть от того, попало ли списание тикетов во «внутренний» сток (дренаж)
 * или во внешний (смерть, точка, техника), — см. комментарий в {@link #onServerTick}.
 *
 * <p>При {@code match.enabled = false} не делает ничего: захват точек остаётся под
 * ручным управлением {@code /pjm capturepoint}, мод работает как до перехода на матчи.</p>
 */
public final class MatchManager {

    private static int tickCounter;

    /** Последняя объявленная причина ожидания в лобби — чтобы не спамить ею раз в секунду. */
    private static String lastAnnouncedGate = "";

    private MatchManager() {}

    public static void onServerTick(MinecraftServer server) {
        if (server == null || !Config.isMatchEnabled()) return;

        MatchSavedData data = MatchSavedData.get(server);
        long now = System.currentTimeMillis();

        // Каждый реальный тик, а не раз в секунду вместе с остальной машиной фаз: дренаж —
        // такой же сток тикетов, как смерть/точка/техника, только живёт не во внешнем
        // Forge-событии, а здесь, внутри тика матча. checkLastSurvivor обязана идти СРАЗУ
        // после applyDrain и больше ничего между ними не должно вставать — иначе она снова
        // увидит списания внешних стоков этого тика, но не увидит ещё не отработавший
        // дренаж (или наоборот), и исход опять зависел бы от того, какой сток «внутренний»,
        // а какой «внешний». Любой новый внутренний сток — сюда же, до checkLastSurvivor.
        if (data.phase() == MatchPhase.BATTLE) {
            applyDrain(server, data, now);
            checkLastSurvivor(server, data);
        }

        if (++tickCounter < 20) return; // раз в секунду: фазы меряются реальным временем
        tickCounter = 0;

        switch (data.phase()) {
            case LOBBY -> tickLobby(server, data, now);
            case STAGING -> tickStaging(server, data, now);
            case BATTLE -> tickBattle(server, data, now);
            case RESULTS -> tickResults(server, data, now);
        }

        syncAll(server);
    }

    // ------------------------------------------------------------------ фазы

    /**
     * Лобби ждёт набора игроков, потом ведёт отсчёт {@code match.lobbySeconds} и стартует раунд.
     *
     * <p>Дедлайн {@code 0} означает «отсчёт ещё не пошёл» — ровно то состояние, под которое
     * {@code MatchSavedData.setPhase} и задумывался. Набор не собран → дедлайн держится в нуле,
     * а уже начатый отсчёт отменяется: иначе раунд стартовал бы на опустевшем сервере и час
     * крутил пустой бой, сбрасывая поле боя каждый цикл.</p>
     */
    private static void tickLobby(MinecraftServer server, MatchSavedData data, long now) {
        int required = Config.getMatchMinPlayers();
        Map<String, Integer> populated = readyByTeam(server);
        int ready = populated.values().stream().mapToInt(Integer::intValue).sum();
        MatchRules.LobbyGate gate = MatchRules.lobbyGate(ready, required,
                populated.keySet(), teamsWithOwnBase(server));

        long was = data.phaseEndsAtMs();
        long deadline = MatchRules.lobbyDeadline(gate.open(), was, now,
                Config.getMatchLobbySeconds() * 1000L);

        if (deadline != was) {
            data.setPhase(MatchPhase.LOBBY, deadline);
            if (deadline == 0L) {
                broadcast(server, "Условия старта больше не выполнены — отсчёт до боя остановлен.");
            } else {
                lastAnnouncedGate = ""; // отменённый отсчёт должен снова объявить статус
                broadcast(server, "Условия старта выполнены (" + ready + " игр.) — бой через "
                        + Config.getMatchLobbySeconds() + " сек.");
            }
        }

        if (!gate.open()) {
            announceGate(server, gate, ready, required);
            return;
        }
        if (now >= deadline) startRound(server, "истёк отсчёт лобби");
    }

    /**
     * Готовые к бою по фракциям: онлайн, не спектейтор, не creative и уже выбравший боевую
     * сторону. Считаем именно выбравших, а не всех онлайн: сброс раунда снимает всех со
     * scoreboard-команд, и «десять человек онлайн, из которых никто не выбрал сторону» — это
     * ровно тот пустой бой, от которого гейт и защищает. Разбивка по фракциям нужна тому же
     * гейту: бой в одни ворота не начинается.
     */
    private static Map<String, Integer> readyByTeam(MinecraftServer server) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || player.isCreative()) continue;
            String team = Teams.resolvePlayerTeamId(player);
            if (team == null || !Teams.isCombatTeam(team)) continue;
            counts.merge(team, 1, Integer::sum);
        }
        return counts;
    }

    /** Число готовых к бою игроков — для `/pjm match status`. */
    public static int readyPlayers(MinecraftServer server) {
        return readyByTeam(server).values().stream().mapToInt(Integer::intValue).sum();
    }

    /**
     * Причина ожидания в actionbar — только когда она изменилась: ждать можно часами, и
     * сообщение раз в секунду было бы спамом. Незакрытая разметка карты уходит ещё и в лог:
     * игрок её не устранит, а админ в лобби может и не стоять.
     */
    private static void announceGate(MinecraftServer server, MatchRules.LobbyGate gate,
                                     int ready, int required) {
        String key = gate.key() + ":" + ready;
        if (key.equals(lastAnnouncedGate)) return;
        lastAnnouncedGate = key;

        Component message = switch (gate.reason()) {
            case "factions" -> Component.translatable("gui.pjmbasemod.match.waiting_factions",
                    MatchRules.MIN_FACTIONS);
            case "base" -> Component.translatable("gui.pjmbasemod.match.waiting_base",
                    Teams.displayName(server, gate.teamId()));
            default -> Component.translatable("gui.pjmbasemod.match.waiting_players",
                    ready, required);
        };
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.displayClientMessage(message, true);
        }
        if ("base".equals(gate.reason())) {
            PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                    "матч: раунд не стартует — у фракции " + gate.teamId()
                            + " нет завершённой зоны базы");
        }
    }

    private static void tickStaging(MinecraftServer server, MatchSavedData data, long now) {
        // Подготовка = все сидят на своих базах. Вышедшего возвращаем: иначе можно
        // занять точки до сигнала к бою. Набор команд с зоной считаем один раз на тик,
        // а не на каждого игрока — иначе список зон обходился бы лишний раз в цикле.
        java.util.Set<String> teamsWithBase = teamsWithOwnBase(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || player.isCreative()) continue;
            String team = Teams.resolvePlayerTeamId(player);
            if (team == null || team.isBlank() || !teamsWithBase.contains(team)) continue;
            if (ru.liko.pjmbasemod.common.basezone.BaseZoneManager.isInsideOwnZone(player)) continue;
            teleportToOwnBase(server, player);
            player.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.match.staging_locked"), true);
        }

        if (now < data.phaseEndsAtMs()) return;
        data.setPhase(MatchPhase.BATTLE, now + Config.getMatchBattleMinutes() * 60_000L);
        data.markDrain(now);
        markNonParticipants(server, data);
        CapturePointManager.setEnabled(server, true);
        broadcast(server, "Бой начался.");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE, "матч: фаза BATTLE");
    }

    /**
     * Фракции без игроков в этом раунде не играют — помечаем их выбывшими на входе в бой.
     *
     * <p>Иначе такая фракция тикеты терять не может (умирать некому, точек нет) и до последней
     * минуты боя блокирует условие «осталась одна фракция»: единственный её сток — пассивный
     * дренаж, который при дефолтных настройках сжигает пул почти за всю длину раунда. Заодно это
     * ровно та семантика, которую спека закладывает Invasion-сценариям: сторона, не играющая в
     * этом раунде, не показывается в выборе фракции и не участвует в балансе.</p>
     *
     * <p>Решение снимается один раз, на входе в BATTLE, а не проверяется каждый тик: живая
     * проверка воевала бы с рестартом сервера посреди раунда — первый же тик с пустым (или
     * ещё не собравшимся) списком игроков объявил бы победителем ту фракцию, чей игрок
     * переподключился первым. Гейт лобби к этому моменту уже подтвердил, что игроки есть.</p>
     *
     * <p>Состав берётся из ростера scoreboard-команды, а не из онлайна: сброс раунда снимает всех
     * с команд, поэтому ростер — это ровно «кто выбрал сторону в этом раунде», включая тех, кто
     * успел отключиться. По онлайну решение зависело бы от секунды: игрок, вышедший ровно на
     * границе STAGING → BATTLE, вычеркнул бы свою фракцию из раунда целиком.</p>
     *
     * <p>Вырожденный раунд, запущенный админом через {@code /pjm match start} в одиночку, не
     * трогаем вовсе: иначе проверка выжившего закрыла бы его в первый же тик и тестировать
     * бой соло стало бы нельзя.</p>
     */
    private static void markNonParticipants(MinecraftServer server, MatchSavedData data) {
        Set<String> rostered = new LinkedHashSet<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            net.minecraft.world.scores.PlayerTeam roster =
                    server.getScoreboard().getPlayerTeam(team.id());
            if (roster != null && !roster.getPlayers().isEmpty()) rostered.add(team.id());
        }
        if (rostered.size() < MatchRules.MIN_FACTIONS) return;
        for (Config.ConfiguredTeam team : Teams.all()) {
            if (rostered.contains(team.id()) || data.isEliminated(team.id())) continue;
            data.eliminate(team.id());
            broadcast(server, "Фракция " + Teams.displayName(server, team.id())
                    + " в этом раунде не участвует: нет игроков.");
            PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                    "матч: фракция " + team.id() + " не участвует в раунде (нет игроков)");
        }
    }

    /** Команды, у которых есть завершённая зона базы — гейт подготовки касается только их. */
    private static java.util.Set<String> teamsWithOwnBase(MinecraftServer server) {
        java.util.Set<String> teams = new java.util.HashSet<>();
        for (BaseZone zone : BaseZoneSavedData.get(server).zones()) {
            if (zone.isComplete() && !zone.owner().isBlank()) teams.add(zone.owner());
        }
        return teams;
    }

    /** Дренаж и проверка выбывания — в {@link #onServerTick}, до этого throttled-вызова. */
    private static void tickBattle(MinecraftServer server, MatchSavedData data, long now) {
        if (now >= data.phaseEndsAtMs()) {
            finishRound(server, data, MatchRules.timeoutWinner(
                    pointsByTeam(server, data), data.ticketsByTeam()), "время боя вышло");
        }
    }

    private static void tickResults(MinecraftServer server, MatchSavedData data, long now) {
        if (now < data.phaseEndsAtMs()) return;
        resetRound(server, data);
        data.setPhase(MatchPhase.LOBBY, 0L);
        broadcast(server, "Новый раунд: выбирайте фракцию.");
    }

    /**
     * Сброс поля боя: прогресс раунда, точки в стартовую расстановку, снятие со
     * scoreboard-команд, очистка техники и предметов, все в лобби.
     */
    private static void resetRound(MinecraftServer server, MatchSavedData data) {
        ru.liko.pjmbasemod.common.wipe.WipeService.resetForRound(server);
        // Выбывание — состояние закончившегося раунда, не всего поля боя (WipeService про
        // MatchSavedData не знает и им не пользуется общий /pjm wipe all confirm). Чистим
        // здесь, а не только в beginRound: иначе гейт handleSelection запирал бы фракцию
        // ещё весь LOBBY следующего раунда, до фактического старта STAGING.
        data.clearEliminated();
        data.clearTickets();
        // Личный счёт уже конвертирован в XP в finishRound и разослан экраном итогов. Держать
        // его весь следующий LOBBY незачем: beginRound всё равно начнёт с нуля, а до него
        // stats() отдавал бы статистику прошлого раунда любому новому потребителю.
        data.clearStats();

        CapturePointSavedData points = CapturePointSavedData.get(server);
        Map<String, String> startingOwners = data.startingOwners();
        for (CapturePointSavedData.Entry entry : points.entries()) {
            String owner = startingOwners.getOrDefault(entry.id, "");
            entry.ownerTeamId = owner;
            entry.ownerColor = owner.isEmpty() ? Teams.NEUTRAL_COLOR : Teams.color(server, owner);
            entry.captureTeamId = "";
            entry.progressTicks = owner.isEmpty() ? 0 : Integer.MAX_VALUE;
        }
        points.setDirty();
        CapturePointManager.broadcastMapSync(server, points, "match_reset");

        int unteamed = 0;
        for (Config.ConfiguredTeam team : Teams.all()) {
            net.minecraft.world.scores.PlayerTeam scoreboardTeam =
                    server.getScoreboard().getPlayerTeam(team.id());
            if (scoreboardTeam == null) continue;
            for (String name : List.copyOf(scoreboardTeam.getPlayers())) {
                server.getScoreboard().removePlayerFromTeam(name, scoreboardTeam);
                unteamed++;
            }
        }

        int cleared = Config.isMatchClearEntitiesOnReset() ? clearBattlefieldEntities(server) : 0;

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ru.liko.pjmbasemod.common.dimension.LobbyService.sendToLobby(player);
        }

        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: раунд сброшен — снято со scoreboard-команд " + unteamed
                        + ", удалено entity " + cleared);
    }

    /**
     * Удаляет технику SBW и лежащие предметы. Лобби пропускаем: игроки в этот момент уже там,
     * поле боя — это не оно, а выброшенные в лобби предметы к прошлому раунду отношения не имеют.
     */
    private static int clearBattlefieldEntities(MinecraftServer server) {
        int removed = 0;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension() == ru.liko.pjmbasemod.common.dimension.PjmDimensions.LOBBY) continue;
            java.util.List<net.minecraft.world.entity.Entity> toRemove = new java.util.ArrayList<>();
            for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
                if (entity instanceof net.minecraft.world.entity.item.ItemEntity
                        || ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier.isVehicleEntity(entity)) {
                    toRemove.add(entity);
                }
            }
            for (net.minecraft.world.entity.Entity entity : toRemove) entity.discard();
            removed += toRemove.size();
        }
        return removed;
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

    /** Принудительный финал раунда админом: победитель считается как по таймауту. */
    public static void endRoundByCommand(MinecraftServer server) {
        MatchSavedData data = MatchSavedData.get(server);
        if (data.phase() != MatchPhase.BATTLE) {
            data.setPhase(MatchPhase.RESULTS,
                    System.currentTimeMillis() + Config.getMatchResultsSeconds() * 1000L);
            return;
        }
        finishRound(server, data, MatchRules.timeoutWinner(
                pointsByTeam(server, data), data.ticketsByTeam()), "команда админа");
    }

    /** Финал раунда: объявление победителя, фаза RESULTS, XP-бонус победителю. Сброс поля боя — в {@link #resetRound}. */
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

        awardAndAnnounceResults(server, data, winner);
    }

    /**
     * Личный счёт → XP, затем адресная рассылка итогов.
     *
     * <p>Порядок обязателен: {@code xpBefore} снимается до начислений, иначе полоса на
     * экране итогов стартовала бы уже с конечного значения и анимации не было бы.</p>
     */
    private static void awardAndAnnounceResults(MinecraftServer server, MatchSavedData data,
                                                @Nullable String winner) {
        double multiplier = Config.getMatchScoreToXpMultiplier();
        int winnerBonus = Config.getMatchWinnerXpBonus();
        Map<UUID, MatchSavedData.RoundStat> stats = data.stats();
        RankSavedData ranks = RankSavedData.get(server);

        // Получатели — все, кто набрал счёт (в том числе вышедшие), плюс все онлайн:
        // член победившей фракции без единого очка бонус всё равно заслужил.
        Set<UUID> recipients = new LinkedHashSet<>(stats.keySet());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            recipients.add(player.getUUID());
        }

        Map<UUID, Integer> xpBefore = new LinkedHashMap<>();
        Map<UUID, Integer> earned = new LinkedHashMap<>();
        for (UUID id : recipients) {
            MatchSavedData.RoundStat stat = stats.get(id);
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            String team = online != null ? teamOf(online) : (stat == null ? "" : stat.teamId);

            int gain = MatchRules.scoreToXp(stat == null ? 0 : stat.score, multiplier);
            if (winner != null && winner.equals(team)) gain += winnerBonus;

            xpBefore.put(id, ranks.xp(id));
            earned.put(id, gain);
        }

        for (Map.Entry<UUID, Integer> entry : earned.entrySet()) {
            int gain = entry.getValue();
            if (gain <= 0) continue;
            ServerPlayer online = server.getPlayerList().getPlayer(entry.getKey());
            if (online != null) {
                ru.liko.pjmbasemod.common.rank.RankService.addXpDirect(online, gain, "match_score");
            } else {
                ru.liko.pjmbasemod.common.rank.RankService.addXpOffline(
                        server, entry.getKey(), gain, "match_score");
            }
        }

        List<MatchResultsPacket.TeamResult> teams = new java.util.ArrayList<>();
        Map<String, Integer> points = pointsByTeam(server, data);
        for (Config.ConfiguredTeam team : Teams.all()) {
            teams.add(new MatchResultsPacket.TeamResult(
                    team.id(), Teams.displayName(server, team.id()), Teams.color(server, team.id()),
                    data.tickets(team.id()), points.getOrDefault(team.id(), 0),
                    data.isEliminated(team.id())));
        }

        List<MatchResultsPacket.PlayerResult> rows = new java.util.ArrayList<>();
        for (UUID id : recipients) {
            MatchSavedData.RoundStat stat = stats.get(id);
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            String name = online != null ? online.getGameProfile().getName()
                    : (stat == null ? "" : stat.name);
            if (name.isBlank()) continue; // ник неизвестен — строку рисовать нечем
            String team = online != null ? teamOf(online) : (stat == null ? "" : stat.teamId);
            // Звание берётся уже ПОСЛЕ начисления: таблица показывает итоговое,
            // а не то, с которым игрок входил в раунд.
            ru.liko.pjmbasemod.common.rank.RankDefinition rank =
                    ru.liko.pjmbasemod.common.rank.RankRegistry.get().rankForXp(ranks.xp(id));
            rows.add(new MatchResultsPacket.PlayerResult(id, name, team,
                    Teams.color(server, team),
                    stat == null ? 0 : stat.score,
                    stat == null ? 0 : stat.kills,
                    stat == null ? 0 : stat.deaths,
                    stat == null ? 0 : stat.captures,
                    rank.displayName(), rank.icon()));
        }
        rows.sort(java.util.Comparator
                .comparingInt(MatchResultsPacket.PlayerResult::score).reversed()
                .thenComparing(MatchResultsPacket.PlayerResult::name));

        List<MatchResultsPacket.RankStep> ladder = new java.util.ArrayList<>();
        for (ru.liko.pjmbasemod.common.rank.RankDefinition rank
                : ru.liko.pjmbasemod.common.rank.RankRegistry.get().config().ranks()) {
            ladder.add(new MatchResultsPacket.RankStep(
                    rank.minXp(), rank.displayName(), rank.icon(), rank.accentColorRgb()));
        }

        int duration = Config.getMatchResultsSeconds();
        String winnerId = winner == null ? "" : winner;
        String winnerName = winner == null ? "" : Teams.displayName(server, winner);
        int winnerColor = winner == null ? 0 : Teams.color(server, winner);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            ru.liko.pjmbasemod.common.network.PjmNetworking.sendToPlayer(player,
                    new MatchResultsPacket(winnerId, winnerName, winnerColor,
                            List.copyOf(teams), List.copyOf(rows),
                            xpBefore.getOrDefault(id, 0), earned.getOrDefault(id, 0),
                            List.copyOf(ladder), duration));
        }
    }

    // ------------------------------------------------- статистика раунда

    /**
     * Копить статистику имеет смысл только в бою: вне его действия идут прямо в XP,
     * а счёт раунда не существует.
     */
    private static boolean recording(@Nullable ServerPlayer player) {
        return player != null && player.getServer() != null
                && Config.isMatchEnabled() && isBattle(player.getServer());
    }

    private static String teamOf(ServerPlayer player) {
        String team = Teams.resolvePlayerTeamId(player);
        return team == null ? "" : team;
    }

    /** Личный счёт: вызывается из единственного гейта в {@code RankService.addXp}. */
    public static void recordScore(ServerPlayer player, int delta) {
        if (!recording(player) || delta == 0) return;
        MatchSavedData.get(player.getServer()).addScore(player.getUUID(),
                player.getGameProfile().getName(), teamOf(player), delta);
    }

    /**
     * Учёт убийства. Считается только убийство врага: тимкилл уже наказан отрицательным
     * счётом и раздувать им колонку убийств незачем. Живёт здесь, а не в
     * {@code RankService}, чтобы статистика не зависела от того, включены ли ранги.
     */
    public static void onPlayerKill(@Nullable ServerPlayer killer, ServerPlayer victim) {
        if (killer == null || victim == null || killer == victim || !recording(killer)) return;
        String killerTeam = teamOf(killer);
        String victimTeam = teamOf(victim);
        if (killerTeam.isEmpty() || victimTeam.isEmpty() || killerTeam.equals(victimTeam)) return;
        MatchSavedData.get(killer.getServer()).addKill(killer.getUUID(),
                killer.getGameProfile().getName(), killerTeam);
    }

    /**
     * Учёт захвата точки. ponytail: вызывается там же, где начисляется XP за захват,
     * поэтому при {@code ranks.json → sectorCaptureXp = 0} колонка захватов останется
     * нулевой. Апгрейд — собственный обход полигона в {@code CapturePointManager},
     * если счётчик понадобится независимо от наград.
     */
    public static void recordCapture(ServerPlayer player) {
        if (!recording(player)) return;
        MatchSavedData.get(player.getServer()).addCapture(player.getUUID(),
                player.getGameProfile().getName(), teamOf(player));
    }

    // --------------------------------------------------------------- тикеты

    /**
     * Единственная точка списания тикетов. Здесь же ловится выбывание — иначе его
     * пришлось бы проверять у каждого стока отдельно и один из них рано или поздно забыли бы.
     */
    public static void spendTickets(MinecraftServer server, String teamId, int amount, String reason) {
        if (server == null || !isBattle(server) || teamId == null || teamId.isBlank() || amount <= 0) return;
        MatchSavedData data = MatchSavedData.get(server);
        if (data.isEliminated(teamId)) return;

        int left = data.addTickets(teamId, -amount);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: " + teamId + " −" + amount + " тикетов (" + reason + "), осталось " + left);
        if (left <= 0) eliminateTeam(server, data, teamId);
    }

    /** Возврат тикетов (отменённая сборка гаража на этапе 3). */
    public static void refundTickets(MinecraftServer server, String teamId, int amount, String reason) {
        if (server == null || !isBattle(server) || teamId == null || teamId.isBlank() || amount <= 0) return;
        MatchSavedData data = MatchSavedData.get(server);
        if (data.isEliminated(teamId)) return;
        data.addTickets(teamId, amount);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: " + teamId + " +" + amount + " тикетов (" + reason + ")");
    }

    /**
     * Можно ли игроку встать в эту фракцию прямо сейчас. Запрещена именно **смена** уже выбранной
     * стороны в фазе BATTLE: перебежчик к лидеру за секунду до конца забирал бы
     * {@code match.winnerXpBonus} ни за что, а его прежняя фракция теряла бы бойца безнаказанно.
     *
     * <p>Первый выбор в раунде разрешён всегда — иначе вошедший посреди боя не смог бы играть
     * вовсе. OP и админ в creative/spectator гейт не видят: им сторону меняют по делу.</p>
     */
    public static boolean canJoinTeam(ServerPlayer player, String targetTeamId) {
        if (player == null || player.getServer() == null || !Config.isMatchEnabled()) return true;
        if (player.hasPermissions(2) || player.isCreative() || player.isSpectator()) return true;
        if (!isBattle(player.getServer())) return true;
        String current = Teams.resolvePlayerTeamId(player);
        if (current == null || !Teams.isCombatTeam(current)) return true;
        return current.equals(targetTeamId);
    }

    public static boolean isTeamEliminated(MinecraftServer server, String teamId) {
        if (server == null || !Config.isMatchEnabled() || teamId == null || teamId.isBlank()) return false;
        return MatchSavedData.get(server).isEliminated(teamId);
    }

    /**
     * Гейт выбывшей фракции: её игрок не должен оказаться на поле боя. Одного телепорта из
     * {@link #eliminateTeam} мало — путь назад открывает ровно та смерть, которая фракцию и
     * добила: {@code sendToLobby} отрабатывает по ещё не респавнувшемуся трупу, а экран
     * развёртывания возвращает игрока ванильным {@code respawn()} на точку возрождения.
     * Проверка здесь закрывает и его, и любой другой путь обратно (телепорт админа,
     * чужие механики) — они все проходят через тик игрока.
     *
     * <p>Телепортом не спамит: после первого возврата гасится проверкой измерения. Вне фазы
     * боя и при выключенных матчах молчит, админа в creative/spectator не трогает.</p>
     */
    public static void onPlayerTick(ServerPlayer player) {
        if (player == null || player.getServer() == null || !Config.isMatchEnabled()) return;
        if (player.isSpectator() || player.isCreative()) return;
        if (player.isDeadOrDying() || player.isRemoved()) return;
        if (player.level().dimension() == ru.liko.pjmbasemod.common.dimension.PjmDimensions.LOBBY) return;

        MinecraftServer server = player.getServer();
        MatchSavedData data = MatchSavedData.get(server);
        if (data.phase() != MatchPhase.BATTLE) return;

        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || !data.isEliminated(team)) return;

        ru.liko.pjmbasemod.common.dimension.LobbyService.sendToLobby(player);
        player.displayClientMessage(Component.translatable(
                "gui.pjmbasemod.match.faction_eliminated", Teams.displayName(server, team)), true);
    }

    /**
     * Фракция выбыла: её точки в нейтраль, игроки в лобби. Со scoreboard-команды их не
     * снимаем — иначе выбывание обходилось бы переходом в живую фракцию.
     *
     * <p>Победителя здесь не решаем: если в этом же тике независимо выбывает и другая
     * фракция (другой сток — см. {@code spendTickets}), финал должен учитывать обе, а не
     * тот, что успел первым. Решение — единое, в {@link #onServerTick} после всех стоков тика.</p>
     */
    private static void eliminateTeam(MinecraftServer server, MatchSavedData data, String teamId) {
        data.eliminate(teamId);

        CapturePointSavedData points = CapturePointSavedData.get(server);
        boolean changed = false;
        for (CapturePointSavedData.Entry entry : points.entries()) {
            if (!teamId.equals(entry.ownerTeamId)) continue;
            entry.ownerTeamId = "";
            entry.ownerColor = Teams.NEUTRAL_COLOR;
            entry.captureTeamId = "";
            entry.progressTicks = 0;
            changed = true;
        }
        if (changed) {
            points.setDirty();
            CapturePointManager.broadcastMapSync(server, points, "match_elimination");
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (teamId.equals(Teams.resolvePlayerTeamId(player))) {
                ru.liko.pjmbasemod.common.dimension.LobbyService.sendToLobby(player);
            }
        }

        broadcast(server, "Фракция " + Teams.displayName(server, teamId) + " выбыла: тикеты кончились.");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE, "матч: выбыла фракция " + teamId);
    }

    /** Осталась одна невыбывшая фракция — она победитель, раунд заканчивается. */
    private static void checkLastSurvivor(MinecraftServer server, MatchSavedData data) {
        String survivor = null;
        int alive = 0;
        for (Config.ConfiguredTeam team : Teams.all()) {
            if (data.isEliminated(team.id())) continue;
            alive++;
            survivor = team.id();
        }
        if (alive <= 1) finishRound(server, data, survivor, "осталась одна фракция");
    }

    // ------------------------------------------------------ четыре стока тикетов

    /** Сток 1: смерть игрока. Списывается на смерть, а не на респавн — иначе «умер и вышел» бесплатен. */
    public static void onPlayerDeath(ServerPlayer victim) {
        if (victim == null || victim.getServer() == null) return;
        if (recording(victim)) {
            MatchSavedData.get(victim.getServer()).addDeath(victim.getUUID(),
                    victim.getGameProfile().getName(), teamOf(victim));
        }
        String team = Teams.resolvePlayerTeamId(victim);
        spendTickets(victim.getServer(), team, Config.getMatchTicketsPerDeath(), "смерть");
    }

    /** Сток 2: точка нейтрализована — платит тот, у кого её отобрали. */
    public static void onPointLost(MinecraftServer server, String previousOwner, String pointDisplayName) {
        spendTickets(server, previousOwner, Config.getMatchTicketsPerPointLoss(),
                "потеряна точка «" + pointDisplayName + "»");
    }

    /** Сток 3: уничтожена техника — платит её фракция по supplyCost из каталога. */
    public static void onVehicleDestroyed(net.minecraft.world.entity.Entity vehicle) {
        if (vehicle == null || vehicle.getServer() == null) return;
        MinecraftServer server = vehicle.getServer();
        var record = ru.liko.pjmbasemod.common.fleet.VehicleFleetSavedData.get(server)
                .find(vehicle.getUUID());
        if (record == null || record.teamId.isBlank()) return;
        var definition = ru.liko.pjmbasemod.common.garage.VehicleRegistry.get().get(record.defId);
        if (definition == null) return;
        int cost = (int) Math.round(definition.supplyCost() * Config.getMatchVehicleTicketMultiplier());
        spendTickets(server, record.teamId, cost, "уничтожена техника " + record.defId);
    }

    /** Сток 4: пассивный дренаж отстающих. Вызывается из тика фазы боя. */
    private static void applyDrain(MinecraftServer server, MatchSavedData data, long now) {
        if (now < data.lastDrainAtMs() + Config.getMatchDrainIntervalSeconds() * 1000L) return;
        data.markDrain(now);
        Map<String, Integer> losses = MatchRules.drain(
                pointsByTeam(server, data), Config.getMatchDrainPerPointBehind());
        losses.forEach((team, amount) -> spendTickets(server, team, amount, "отставание по точкам"));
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
     *
     * <p>Плацдармы (точки, привязанные к зоне базы) не считаются: они неотбираемы
     * ({@code CapturePointManager} форсит владельца каждый тик), то есть спорной территории не
     * измеряют. Считать их — значит дать фракции с двумя базовыми точками постоянную фору и в
     * тайбрейке по числу точек, и в дренаже отстающих, причём из-за разметки карты, а не из-за
     * боя.</p>
     */
    public static Map<String, Integer> pointsByTeam(MinecraftServer server, MatchSavedData data) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            if (!data.isEliminated(team.id())) counts.put(team.id(), 0);
        }
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(server).entries()) {
            if (entry.ownerTeamId.isEmpty()) continue;
            if (CapturePointManager.baseZoneOwner(server, entry) != null) continue;
            counts.computeIfPresent(entry.ownerTeamId, (id, count) -> count + 1);
        }
        return counts;
    }

    /**
     * Пересъём стартовой расстановки по текущим владельцам точек — `/pjm match snapshot`.
     *
     * <p>Автоматически снимок берётся один раз, при первом старте матча, и дальше служит
     * пресетом каждого сброса раунда. Если тот первый старт случился при перекошенной
     * расстановке (или карту с тех пор переразметили), исправить это иначе было нечем: условие
     * «снимок пуст» больше не выполняется никогда. Пересъём в конец раунда не вешаем — тогда
     * пресетом становилась бы итоговая расстановка боя, а не стартовая.</p>
     *
     * @return сколько точек попало в снимок
     */
    public static int resnapshotStartingOwners(MinecraftServer server) {
        MatchSavedData data = MatchSavedData.get(server);
        captureStartingOwners(server, data);
        int size = data.startingOwners().size();
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: стартовая расстановка переснята, точек " + size);
        return size;
    }

    /** Снимок текущих владельцев точек — пресет для сброса раунда (до сценариев этапа 2). */
    private static void captureStartingOwners(MinecraftServer server, MatchSavedData data) {
        Map<String, String> owners = new LinkedHashMap<>();
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(server).entries()) {
            owners.put(entry.id, entry.ownerTeamId);
        }
        data.captureStartingOwners(owners);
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

    // -------------------------------------------------------- синхронизация

    public static void sendInitialSync(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        MinecraftServer server = player.getServer();
        if (!Config.isMatchEnabled()) {
            ru.liko.pjmbasemod.common.network.PjmNetworking.sendToPlayer(
                    player, ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.empty());
            return;
        }
        MatchSavedData data = MatchSavedData.get(server);
        ru.liko.pjmbasemod.common.network.PjmNetworking.sendToPlayer(
                player, buildSync(data, buildLines(server, data), player));
    }

    /**
     * Снапшот собирается на каждого игрока: HUD должен знать, какая из полос тикетов
     * его собственная. Дорогая часть — строки фракций и подсчёт точек — считается
     * один раз за тик и переиспользуется, персонально меняется только {@code myTeamId}.
     */
    public static void syncAll(MinecraftServer server) {
        if (server == null) return;
        if (!Config.isMatchEnabled()) {
            ru.liko.pjmbasemod.common.network.PjmNetworking.sendToAll(
                    server, ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.empty());
            return;
        }
        MatchSavedData data = MatchSavedData.get(server);
        List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.TeamLine> lines =
                buildLines(server, data);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ru.liko.pjmbasemod.common.network.PjmNetworking.sendToPlayer(
                    player, buildSync(data, lines, player));
        }
    }

    /** Порядок строк — порядок объявления фракций в конфиге, чтобы HUD не прыгал. */
    private static List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.TeamLine>
            buildLines(MinecraftServer server, MatchSavedData data) {
        Map<String, Integer> points = pointsByTeam(server, data);
        int startTickets = Config.getMatchStartTickets();
        List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.TeamLine> lines =
                new java.util.ArrayList<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            lines.add(new ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.TeamLine(
                    team.id(),
                    Teams.displayName(server, team.id()),
                    Teams.color(server, team.id()),
                    data.tickets(team.id()),
                    startTickets,
                    points.getOrDefault(team.id(), 0),
                    data.isEliminated(team.id())));
        }
        return List.copyOf(lines);
    }

    private static ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket buildSync(
            MatchSavedData data,
            List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.TeamLine> lines,
            ServerPlayer player) {
        long secondsLeft = data.phaseEndsAtMs() <= 0 ? 0
                : Math.max(0L, (data.phaseEndsAtMs() - System.currentTimeMillis()) / 1000L);
        String myTeam = Teams.resolvePlayerTeamId(player);
        return new ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket(
                true, data.phase().name(),
                (int) Math.min(Integer.MAX_VALUE, secondsLeft),
                myTeam == null ? "" : myTeam,
                lines);
    }
}
