package ru.liko.pjmbasemod.common.match;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.basezone.BaseZone;
import ru.liko.pjmbasemod.common.basezone.BaseZoneSavedData;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointManager;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointSavedData;
import ru.liko.pjmbasemod.common.faction.FactionSelectionRules;
import ru.liko.pjmbasemod.common.logging.LogCategory;
import ru.liko.pjmbasemod.common.logging.PjmActionLogger;
import ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket;
import ru.liko.pjmbasemod.common.rank.RankSavedData;
import ru.liko.pjmbasemod.common.role.RoleSavedData;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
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

    /**
     * Голосование за сценарий следующего раунда: кандидаты и голоса живут в памяти, как
     * {@code CommanderElection}. Персистить нечего — фаза итогов длится {@code resultsSeconds},
     * а рестарт посреди неё и так гасит экран у всех.
     */
    private static final List<String> voteCandidates = new java.util.ArrayList<>();
    private static final Map<UUID, String> votes = new LinkedHashMap<>();
    /** Поздние входы: телепортируем только на PlayerTick, когда сущность уже заспавнена. */
    private static final Set<UUID> pendingBaseSpawnsAfterLogin = new HashSet<>();

    private MatchManager() {}

    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (!Config.isMatchEnabled()) {
            MatchSpectatorService.clearPending();
            return;
        }

        MatchSavedData data = MatchSavedData.get(server);
        MatchSpectatorService.onServerTick(server, data);
        long now = System.currentTimeMillis();
        absorbDowntime(server, data, now);

        // Награды уже зафиксированы, а урон гасит PjmServerEvents. Мёртвых
        // возрождаем здесь, на безопасной границе server tick, а не внутри LivingDeathEvent.
        if (data.phase() == MatchPhase.RESULTS) stabilizeResultsPlayers(server, data);

        // Каждый реальный тик, а не раз в секунду вместе с остальной машиной фаз: дренаж —
        // такой же сток тикетов, как смерть/точка/техника, только живёт не во внешнем
        // Forge-событии, а здесь, внутри тика матча. checkLastSurvivor обязана идти СРАЗУ
        // после applyDrain и больше ничего между ними не должно вставать — иначе она снова
        // увидит списания внешних стоков этого тика, но не увидит ещё не отработавший
        // дренаж (или наоборот), и исход опять зависел бы от того, какой сток «внутренний»,
        // а какой «внешний». Любой новый внутренний сток — сюда же, до checkLastSurvivor.
        // Дедлайн имеет приоритет над любым стоком текущего тика. Раньше applyDrain мог
        // списать последний тикет уже после 0:00 и завершить раунд по выбыванию вместо
        // тайм-аута. Проверяем границу каждый тик, а не ждём секундного автомата фаз.
        if (data.phase() == MatchPhase.BATTLE
                && !MatchLifecycleRules.battleOpen(data.phase(), data.phaseEndsAtMs(), now)) {
            tickBattle(server, data, now);
        }
        if (data.phase() == MatchPhase.BATTLE) {
            applyDrain(server, data, now);
            checkLastSurvivor(server, data);
        }

        if (++tickCounter < 20) return; // раз в секунду: фазы меряются реальным временем
        tickCounter = 0;

        if (data.phase() == MatchPhase.BATTLE) {
            accumulateHeldPoints(server, data);
            checkAbandonedTeams(server, data);
        }

        switch (data.phase()) {
            case LOBBY -> tickLobby(server, data, now);
            case STAGING -> tickStaging(server, data, now);
            case BATTLE -> tickBattle(server, data, now);
            case RESULTS -> tickResults(server, data, now);
        }

        syncAll(server);
    }

    /**
     * Простой сервера не должен съедать раунд. Дедлайны фаз абсолютные (так они переживают
     * рестарт), но из-за этого час даунтайма посреди боя — это час, «прошедший» в раунде:
     * первый же тик после запуска объявлял бы таймаут. Разрыв больше {@link #DOWNTIME_MS}
     * между соседними тиками считаем простоем и на его длину сдвигаем дедлайны фазы и дренажа.
     *
     * <p>Порог, а не любой разрыв: обычный лаг-спайк на пару секунд — это честно прошедшее
     * время раунда, компенсировать его нечестно по отношению к тем, кто в это время играл.</p>
     */
    private static void absorbDowntime(MinecraftServer server, MatchSavedData data, long now) {
        long last = data.lastTickAtMs();
        data.markTick(now);
        if (last <= 0 || now <= last) return; // первый тик мира либо перевод часов назад
        long gap = now - last;
        if (gap < DOWNTIME_MS) return;

        data.shiftDeadlines(gap);
        // Отсчёт брошенных фракций начинаем заново: игроки после рестарта заходят не мгновенно.
        emptySinceMs.clear();
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: простой сервера " + (gap / 1000L) + " сек — дедлайны фаз сдвинуты");
    }

    /** С какого разрыва между тиками считаем, что сервер стоял, а не лагал. */
    private static final long DOWNTIME_MS = 30_000L;

    /**
     * Точко-секунды владения: раз в секунду боя каждая фракция получает столько, сколько
     * точек держит. По ним решается таймаут, если срез точек дал ничью, — иначе час
     * удержания и захват за секунду до сирены стоили бы одинаково.
     */
    private static void accumulateHeldPoints(MinecraftServer server, MatchSavedData data) {
        pointsByTeam(server, data).forEach(data::addHeldSeconds);
    }

    /** Фракция → момент, с которого у неё нет ни одного игрока онлайн. Память, не мир: см. {@link #checkAbandonedTeams}. */
    private static final Map<String, Long> emptySinceMs = new LinkedHashMap<>();

    /**
     * Фракция, которую все покинули посреди боя, выбывает по истечении
     * {@code match.abandonGraceSeconds}.
     *
     * <p>{@code markNonParticipants} снимает решение один раз, на входе в BATTLE, и опустевшая
     * позже фракция до конца раунда блокирует условие «осталась одна фракция»: умирать у неё
     * некому, точки она не теряет, единственный сток — пассивный дренаж, которого при дефолтах
     * хватает почти на весь раунд. Живая же проверка без выдержки воевала бы с рестартом
     * сервера — поэтому отсчёт держится в памяти и после перезапуска начинается заново
     * ({@link #absorbDowntime}), а игроки к этому моменту успевают зайти.</p>
     *
     * <p>Ростер scoreboard-команды здесь не годится (в отличие от входа в бой): бросившие раунд
     * с него не снимаются, и по нему фракция навсегда остаётся «заселённой».</p>
     */
    private static void checkAbandonedTeams(MinecraftServer server, MatchSavedData data) {
        int grace = Config.getMatchAbandonGraceSeconds();
        if (grace <= 0) return;
        // Вырожденный раунд, запущенный админом соло, не трогаем — по той же причине, по
        // которой его пропускает markNonParticipants: иначе через grace секунд обе пустые
        // стороны выбыли бы и тестировать бой в одиночку стало бы нельзя.
        if (rosteredTeams(server).size() < MatchRules.MIN_FACTIONS) return;

        Set<String> populated = new LinkedHashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator()) continue;
            String team = Teams.resolvePlayerTeamId(player);
            if (team != null && Teams.isCombatTeam(team)) populated.add(team);
        }

        long now = System.currentTimeMillis();
        for (Config.ConfiguredTeam team : Teams.all()) {
            String id = team.id();
            if (data.isEliminated(id) || populated.contains(id)) {
                emptySinceMs.remove(id);
                continue;
            }
            long since = emptySinceMs.computeIfAbsent(id, key -> now);
            if (now - since < grace * 1000L) continue;
            emptySinceMs.remove(id);
            eliminateTeam(server, data, id, "игроков не осталось");
        }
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
        // Сценарий выбирается уже здесь, а не на старте раунда: экран выбора фракции в лобби
        // обязан знать, кто в этом раунде играет, до того как бой начался.
        ensureScenario(server, data);
        int required = Config.getMatchMinPlayers();
        Map<String, Integer> populated = readyByTeam(server);
        int ready = populated.values().stream().mapToInt(Integer::intValue).sum();
        MatchRules.LobbyGate gate = MatchRules.lobbyGate(ready, required,
                populated.keySet(), teamsWithOwnBase(server), withinSchedule());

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
        Scenario scenario = scenario(server);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || player.isCreative()) continue;
            String team = Teams.resolvePlayerTeamId(player);
            if (team == null || !Teams.isCombatTeam(team)) continue;
            // Фракция вне сценария в этом раунде не играет: считать её готовых — значит открыть
            // гейт лобби составом, который в бой не пойдёт.
            if (scenario != null && !scenario.plays(team)) continue;
            counts.merge(team, 1, Integer::sum);
        }
        return counts;
    }

    /**
     * Внутри ли сейчас окно {@code match.scheduleWindows}. Время локальное серверное — то же,
     * что видит админ в консоли; UTC заставляло бы пересчитывать окна в уме.
     */
    public static boolean withinSchedule() {
        java.time.LocalTime now = java.time.LocalTime.now();
        return MatchRules.withinSchedule(Config.getMatchScheduleWindows(),
                now.getHour() * 60 + now.getMinute());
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
            case "schedule" -> Component.translatable("gui.pjmbasemod.match.waiting_schedule",
                    String.join(", ", Config.getMatchScheduleWindows()));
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
            ru.liko.pjmbasemod.common.basezone.BaseZoneManager.teleportToOwnBase(server, player);
            player.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.match.staging_locked"), true);
        }

        if (now < data.phaseEndsAtMs()) return;
        data.setPhase(MatchPhase.BATTLE, now + battleMinutes(server, data) * 60_000L);
        data.markDrain(now);
        eliminateTeamsWithoutTickets(server, data);
        markNonParticipants(server, data);
        checkLastSurvivor(server, data);
        if (data.phase() != MatchPhase.BATTLE) return;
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
        Set<String> rostered = rosteredTeams(server);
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

    /** Купившая всё в STAGING сторона не должна жить с нулевым пулом до следующей смерти. */
    private static void eliminateTeamsWithoutTickets(MinecraftServer server, MatchSavedData data) {
        for (Config.ConfiguredTeam team : Teams.all()) {
            if (MatchTicketRules.eliminateOnBattleStart(
                    data.tickets(team.id()), data.isEliminated(team.id()))) {
                eliminateTeam(server, data, team.id(), "тикеты кончились в подготовке");
            }
        }
    }

    /**
     * Фракции, за которые в этом раунде вообще кто-то встал. Ростер scoreboard-команды, а не
     * онлайн: сброс раунда снимает всех с команд, значит непустой ростер — это ровно «сторону
     * выбрали», включая тех, кто уже вышел.
     */
    private static Set<String> rosteredTeams(MinecraftServer server) {
        Set<String> rostered = new LinkedHashSet<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            net.minecraft.world.scores.PlayerTeam roster =
                    server.getScoreboard().getPlayerTeam(team.id());
            if (roster != null && !roster.getPlayers().isEmpty()) rostered.add(team.id());
        }
        return rostered;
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
        boolean timedOut = now >= data.phaseEndsAtMs();
        Scenario scenario = scenario(server);

        if (scenario != null && scenario.mode().isInvasion()) {
            String attacker = scenario.attacker();
            String defender = scenario.defender();
            String winner = MatchRules.invasionWinner(
                    pointsByTeam(server, data).getOrDefault(attacker, 0),
                    activePointCount(server, scenario), timedOut, attacker, defender);
            if (winner != null) {
                finishRound(server, data, winner,
                        timedOut ? "время боя вышло — оборона выстояла" : "штурм взял все точки");
            }
            return;
        }

        if (timedOut) {
            finishRound(server, data, MatchRules.timeoutWinner(pointsByTeam(server, data),
                    data.heldSecondsByTeam(), data.ticketsByTeam()), "время боя вышло");
        }
    }

    private static void tickResults(MinecraftServer server, MatchSavedData data, long now) {
        if (now < data.phaseEndsAtMs()) return;
        // Восстановление идёт отдельными порциями в server tick. До его окончания не впускаем
        // игроков в следующий LOBBY: новая подготовка всегда получает уже целую карту.
        if (!ru.liko.pjmbasemod.common.maprestore.MapRestoreService.ensureRestoredForNextRound(server)) return;
        resetRound(server, data);
        data.setPhase(MatchPhase.LOBBY, 0L);
        broadcast(server, "Новый раунд: выбирайте фракцию.");
    }

    /**
     * Сброс поля боя: прогресс раунда, точки в стартовую расстановку, снятие со
     * scoreboard-команд, очистка техники и предметов, все в лобби.
     */
    private static void resetRound(MinecraftServer server, MatchSavedData data) {
        // После рестарта сервера статического pending-состояния нет, поэтому перед
        // cross-dimension телепортом ещё раз гарантируем, что в лобби едет живой player.
        List<ServerPlayer> lobbyPlayers = ensureAlivePlayers(server, true);
        // FactionMenuService смотрит на scoreboard как на источник истины. Снимаем старые
        // команды ДО resetForRound(), который очищает выбор и тут же повторно открывает меню:
        // в обратном порядке игрок ошибочно выглядел уже выбравшим фракцию.
        int unteamed = RoundResetSequence.removeTeamsBeforeReset(
                () -> removePlayersFromCombatTeams(server),
                () -> ru.liko.pjmbasemod.common.wipe.WipeService.resetForRound(server));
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
        data.clearLockedPoints();

        // Ротация сдвигается здесь, а не на старте боя: следующий сценарий должен быть известен
        // уже в лобби — им фильтруется экран выбора фракции и по нему расставляются точки.
        applyVote(server, data);
        applyStartingLayout(server, data, scenario(server), "match_reset");

        // Основной перенос уже произошёл при входе в RESULTS. Здесь догоняем только тех,
        // кто подключился во время экрана итогов или оказался снаружи лобби иным способом.
        for (ServerPlayer player : lobbyPlayers) {
            if (player.level().dimension() != ru.liko.pjmbasemod.common.dimension.PjmDimensions.LOBBY) {
                ru.liko.pjmbasemod.common.dimension.LobbyService.sendToLobby(player);
            }
        }

        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: раунд сброшен — снято со scoreboard-команд " + unteamed);
    }

    private static int removePlayersFromCombatTeams(MinecraftServer server) {
        int removed = 0;
        for (Config.ConfiguredTeam team : Teams.all()) {
            net.minecraft.world.scores.PlayerTeam scoreboardTeam =
                    server.getScoreboard().getPlayerTeam(team.id());
            if (scoreboardTeam == null) continue;
            for (String name : List.copyOf(scoreboardTeam.getPlayers())) {
                server.getScoreboard().removePlayerFromTeam(name, scoreboardTeam);
                removed++;
            }
        }
        return removed;
    }

    /** Удаляет все неигровые entity во всех измерениях, кроме лобби. */
    private static int clearBattlefieldEntities(MinecraftServer server) {
        int removed = 0;
        for (ServerLevel level : server.getAllLevels()) {
            boolean lobby = level.dimension() == ru.liko.pjmbasemod.common.dimension.PjmDimensions.LOBBY;
            java.util.List<net.minecraft.world.entity.Entity> toRemove = new java.util.ArrayList<>();
            for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
                if (RoundEntityCleanupRules.shouldRemove(
                        lobby,
                        entity instanceof net.minecraft.world.entity.player.Player,
                        Pjmbasemod.MODID.equals(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                                .getKey(entity.getType()).getNamespace()),
                        ru.liko.pjmbasemod.common.fleet.VehicleFleetManager.isGarageVehicle(entity))) {
                    toRemove.add(entity);
                }
            }
            for (net.minecraft.world.entity.Entity entity : toRemove) entity.discard();
            removed += toRemove.size();
        }
        return removed;
    }

    private static void clearEntitiesOnResults(MinecraftServer server) {
        if (!Config.isMatchClearEntitiesOnReset()) return;
        int removed = clearBattlefieldEntities(server);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: при входе в RESULTS удалено entity " + removed);
    }

    // -------------------------------------------------------- старт и финал

    /** Старт раунда: тикеты по стартовому пулу, все на базы, фаза STAGING. */
    public static void startRound(MinecraftServer server, String reason) {
        MatchSavedData data = MatchSavedData.get(server);
        long now = System.currentTimeMillis();
        // Grace-период относится только к текущему раунду. Иначе пустовавшая под конец
        // прошлого боя сторона наследовала старый timestamp и выбывала сразу после STAGING.
        emptySinceMs.clear();

        Scenario scenario = ensureScenario(server, data);
        if (data.startingOwners().isEmpty()) captureStartingOwners(server, data);
        // Раунд мог быть запущен админом прямо поверх фазы итогов — голоса за следующий
        // сценарий тогда уже не к чему применять, а до следующего финала они бы дожили.
        voteCandidates.clear();
        votes.clear();

        Map<String, Integer> start = new LinkedHashMap<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            Scenario.Side side = scenario == null ? null : scenario.side(team.id());
            if (scenario != null && side == null) continue; // фракция вне сценария — не играет
            int tickets = side == null || side.tickets() <= 0
                    ? Config.getMatchStartTickets() : side.tickets();
            start.put(team.id(), tickets);
        }
        data.beginRound(now, start);
        // Расстановка приводится к сценарию и на старте: между сбросом прошлого раунда и этим
        // моментом её мог сдвинуть админ, а `/pjm match scenario` вообще меняет сценарий в лобби.
        applyStartingLayout(server, data, scenario, "match_start");
        if (scenario != null) {
            for (Config.ConfiguredTeam team : Teams.all()) {
                if (!scenario.plays(team.id())) data.eliminate(team.id());
            }
            spawnStartVehicles(server, scenario);
        }
        data.setPhase(MatchPhase.STAGING, now + Config.getMatchStagingSeconds() * 1000L);
        // Ручной start разрешён поверх RESULTS: клиент должен закрыть блокирующий экран
        // итогов немедленно, а не ждать следующего секундного sync из onServerTick.
        syncAll(server);

        // /pjm match start разрешён прямо поверх RESULTS: мёртвый игрок не должен
        // попасть в STAGING трупом, а защита фазы итогов обязана сниматься.
        // Развод по базам и join-команды фракции (выдача набора, свой телепорт) — здесь, а не
        // при выборе стороны: в лобби выбравший ждёт старта на платформе (см. holdsInLobby).
        for (ServerPlayer player : ensureAlivePlayers(server, false)) {
            String playerTeam = Teams.resolvePlayerTeamId(player);
            MatchSpectatorService.reconcile(player, true, data.phase(),
                    playerTeam != null && data.isEliminated(playerTeam));
            if (playerTeam != null && Teams.isCombatTeam(playerTeam)
                    && !data.isEliminated(playerTeam) && isTeamPlaying(server, playerTeam)) {
                ru.liko.pjmbasemod.common.faction.FactionJoinActions.run(player, playerTeam);
                // Старые joinCommands могут содержать /tp. Безопасная точка зоны должна быть
                // последним авторитетным перемещением, иначе команда снова загоняет игрока в блоки.
                ru.liko.pjmbasemod.common.basezone.BaseZoneManager.teleportToOwnBase(server, player);
            }
        }
        broadcast(server, "Подготовка к бою: " + Config.getMatchStagingSeconds() + " сек."
                + (scenario == null ? "" : " Сценарий: " + scenario.displayName() + "."));
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: раунд начат (" + reason + ")"
                        + (scenario == null ? "" : ", сценарий " + scenario.id()));
    }

    // -------------------------------------------------------------- сценарии

    /** Сценарий текущего раунда; {@code null} — каталог пуст, играем по снятой расстановке. */
    @Nullable
    public static Scenario scenario(MinecraftServer server) {
        if (server == null || !Config.isMatchEnabled()) return null;
        return ScenarioRegistry.get().get(MatchSavedData.get(server).scenarioId());
    }

    /**
     * Сценарий раунда, выбирая его по ротации, если он ещё не выбран (первый запуск, удалённый
     * из папки id, сброс мира). Возвращает {@code null} только при пустом каталоге сценариев.
     */
    @Nullable
    private static Scenario ensureScenario(MinecraftServer server, MatchSavedData data) {
        Scenario current = ScenarioRegistry.get().get(data.scenarioId());
        if (current != null) return current;
        Scenario next = ScenarioRegistry.get().byRotationIndex(data.rotationIndex());
        if (next != null) data.setScenarioId(next.id());
        return next;
    }

    /**
     * Пропуск сценария без доигрывания раунда: ротация двигается вперёд, расстановка точек
     * сразу приводится к следующему. Раунд при этом не трогается — команда для лобби.
     *
     * @return следующий сценарий или {@code null}, если каталог пуст
     */
    @Nullable
    public static Scenario skipScenario(MinecraftServer server) {
        MatchSavedData data = MatchSavedData.get(server);
        advanceRotation(data);
        Scenario next = ScenarioRegistry.get().get(data.scenarioId());
        applyStartingLayout(server, data, next, "match_scenario_skipped");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: сценарий пропущен, следующий — " + data.scenarioId());
        return next;
    }

    /**
     * Проверка сценария против живого мира: точки существуют, техника есть в каталоге, у каждой
     * стороны хватает точек спавна гаража под её стартовый пул. Всё это на загрузке JSON проверить
     * нельзя — карты и каталога тогда ещё нет.
     *
     * @return список проблем; пустой — сценарий готов к игре
     */
    public static List<String> validateScenario(MinecraftServer server, Scenario scenario) {
        List<String> problems = new java.util.ArrayList<>();

        CapturePointSavedData points = CapturePointSavedData.get(server);
        for (String pointId : scenario.points().keySet()) {
            if (points.entry(pointId) == null) problems.add("нет точки захвата «" + pointId + "»");
        }
        long capturable = points.entries().stream()
                .filter(entry -> scenario.points().isEmpty() || scenario.points().containsKey(entry.id))
                .filter(entry -> CapturePointManager.baseZoneOwner(server, entry) == null)
                .count();
        if (capturable == 0) {
            problems.add("в сценарии нет ни одной отбираемой точки — раунд не решится по точкам");
        }

        Set<String> withBase = teamsWithOwnBase(server);
        scenario.sides().forEach((teamId, side) -> {
            if (!withBase.contains(teamId)) problems.add("у фракции " + teamId + " нет зоны базы");
            for (String defId : side.startVehicles()) {
                if (ru.liko.pjmbasemod.common.garage.VehicleRegistry.get().get(defId) == null) {
                    problems.add("техники «" + defId + "» нет в каталоге (фракция " + teamId + ")");
                }
            }
            int slots = ru.liko.pjmbasemod.common.garage.GarageManager.starterSpawnSlots(server, teamId);
            if (side.startVehicles().size() > slots) {
                problems.add("фракции " + teamId + " не хватит точек спавна гаража: техники "
                        + side.startVehicles().size() + ", точек " + slots);
            }
        });
        return problems;
    }

    // ------------------------------------------- голосование за следующий сценарий

    /** Сколько сценариев показывать на голосовании. Больше трёх карточек на страницу не влезает. */
    private static final int VOTE_CANDIDATES = 3;

    /**
     * Кандидаты в порядке ротации, начиная со следующего. Дедуп нужен для коротких ротаций:
     * при одном-двух сценариях {@code byRotationIndex} по модулю вернёт один и тот же id.
     */
    private static List<String> candidatesFrom(int rotationIndex) {
        List<String> ids = new java.util.ArrayList<>(VOTE_CANDIDATES);
        for (int offset = 1; offset <= VOTE_CANDIDATES; offset++) {
            Scenario next = ScenarioRegistry.get().byRotationIndex(rotationIndex + offset);
            if (next != null && !ids.contains(next.id())) ids.add(next.id());
        }
        return ids;
    }

    /**
     * Голос игрока с экрана итогов. Чужой id молча игнорируется — каталог мог перезагрузиться.
     *
     * <p>Голосуют только игравшие: сторона раунда либо набранный счёт. Иначе зашедший ровно в
     * фазу итогов выбирает следующий бой наравне с теми, кто час его отыграл, а на малом
     * онлайне пара таких заходов решает ротацию целиком.</p>
     */
    public static void vote(ServerPlayer player, String scenarioId) {
        if (player == null || player.getServer() == null) return;
        MatchSavedData state = MatchSavedData.get(player.getServer());
        if (state.phase() != MatchPhase.RESULTS) return;
        if (!Teams.isCombatTeam(Teams.resolvePlayerTeamId(player))
                && state.score(player.getUUID()) == 0) return;
        String clean = ScenarioRegistry.sanitizeId(scenarioId);
        if (!voteCandidates.contains(clean)) return;
        votes.put(player.getUUID(), clean);
        broadcastVotes(player.getServer());
    }

    /** Счётчики голосов всем онлайн; {@code myVote} персонален получателю. */
    private static void broadcastVotes(MinecraftServer server) {
        if (voteCandidates.isEmpty()) return;
        List<Integer> counts = new java.util.ArrayList<>(voteCandidates.size());
        for (String candidate : voteCandidates) {
            int count = 0;
            for (String vote : votes.values()) if (candidate.equals(vote)) count++;
            counts.add(count);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ru.liko.pjmbasemod.common.network.PjmNetworking.sendToPlayer(player,
                    new ru.liko.pjmbasemod.common.network.packet.MatchVoteSyncPacket(
                            List.copyOf(counts), votes.getOrDefault(player.getUUID(), "")));
        }
    }

    /** Кандидаты для {@code MatchResultsPacket}: id, имя и режим — остального клиенту знать незачем. */
    private static List<MatchResultsPacket.ScenarioOption> voteOptions(List<String> ids) {
        List<MatchResultsPacket.ScenarioOption> options = new java.util.ArrayList<>();
        for (String id : ids) {
            Scenario scenario = ScenarioRegistry.get().get(id);
            if (scenario == null) continue;
            options.add(new MatchResultsPacket.ScenarioOption(scenario.id(), scenario.displayName(),
                    scenario.mode().name().toLowerCase(java.util.Locale.ROOT)));
        }
        return options;
    }

    /**
     * Итог голосования вместо простого сдвига ротации. Индекс ротации переставляется на
     * победителя, чтобы дальше ротация продолжалась от него, а не от пропущенного сценария.
     *
     * <p>Голосования не было (пустой каталог, кандидаты не собрались) — обычный
     * {@link #advanceRotation}. Ничья и ноль голосов дают первого кандидата, то есть ровно
     * то же, что дал бы сдвиг ротации на единицу.</p>
     */
    private static void applyVote(MinecraftServer server, MatchSavedData data) {
        String winner = MatchRules.voteWinner(List.copyOf(voteCandidates), votes.values());
        if (winner == null) {
            advanceRotation(data);
            return;
        }
        // Индекс ищем в той же окрестности, из которой собирались кандидаты, — id в ротации
        // может встречаться не один раз, и брать первое вхождение по всему списку неверно.
        for (int offset = 1; offset <= VOTE_CANDIDATES; offset++) {
            Scenario candidate = ScenarioRegistry.get().byRotationIndex(data.rotationIndex() + offset);
            if (candidate != null && winner.equals(candidate.id())) {
                data.setRotationIndex(data.rotationIndex() + offset);
                data.setScenarioId(winner);
                Scenario scenario = ScenarioRegistry.get().get(winner);
                broadcast(server, "Следующий бой: " + (scenario == null ? winner : scenario.displayName())
                        + " (голосов: " + votes.size() + ").");
                PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                        "матч: голосованием выбран сценарий " + winner + ", голосов " + votes.size());
                voteCandidates.clear();
                votes.clear();
                return;
            }
        }
        advanceRotation(data); // победитель исчез из ротации (перезагрузка каталога) — едем дальше
        voteCandidates.clear();
        votes.clear();
    }

    private static void advanceRotation(MatchSavedData data) {
        if (ScenarioRegistry.get().isEmpty()) return;
        data.setRotationIndex(data.rotationIndex() + 1);
        Scenario next = ScenarioRegistry.get().byRotationIndex(data.rotationIndex());
        data.setScenarioId(next == null ? "" : next.id());
    }

    /** Ручной выбор сценария админом: применится со следующим стартом раунда. */
    public static boolean selectScenario(MinecraftServer server, String scenarioId) {
        Scenario scenario = ScenarioRegistry.get().get(scenarioId);
        if (scenario == null) return false;
        MatchSavedData data = MatchSavedData.get(server);
        data.setScenarioId(scenario.id());
        applyStartingLayout(server, data, scenario, "match_scenario_selected");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: выбран сценарий " + scenario.id());
        return true;
    }

    /**
     * Расстановка владельцев точек под сценарий. Точка, не перечисленная в сценарии, уходит в
     * нейтраль: в раунде она всё равно выключена ({@link #isPointActive}), а оставлять на ней
     * прошлого владельца — значит рисовать на карте цвет, за который никто не воюет.
     *
     * <p>Сценарий с пустым списком точек расстановку не переопределяет: пресетом остаётся снимок
     * {@code startingOwners}. Так сценарии можно заводить до того, как размечена карта.</p>
     */
    private static void applyStartingLayout(MinecraftServer server, MatchSavedData data,
                                            @Nullable Scenario scenario, String reason) {
        Map<String, String> preset = scenario == null || scenario.points().isEmpty()
                ? data.startingOwners() : scenario.points();
        boolean fromScenario = scenario != null && !scenario.points().isEmpty();

        CapturePointSavedData points = CapturePointSavedData.get(server);
        for (CapturePointSavedData.Entry entry : points.entries()) {
            String owner = preset.getOrDefault(entry.id, "");
            if (!owner.isEmpty() && !Teams.isCombatTeam(owner)) {
                Pjmbasemod.LOGGER.warn("Match: сценарий {} назначает точке {} неизвестного владельца {}",
                        scenario == null ? "-" : scenario.id(), entry.id, owner);
                owner = "";
            }
            entry.ownerTeamId = owner;
            entry.ownerColor = owner.isEmpty() ? Teams.NEUTRAL_COLOR : Teams.color(server, owner);
            entry.captureTeamId = "";
            entry.progressTicks = owner.isEmpty() ? 0 : Integer.MAX_VALUE;
        }
        if (fromScenario) {
            for (String pointId : preset.keySet()) {
                if (points.entry(pointId) == null) {
                    Pjmbasemod.LOGGER.warn("Match: сценарий {} ссылается на несуществующую точку {}",
                            scenario.id(), pointId);
                }
            }
        }
        points.setDirty();
        CapturePointManager.broadcastMapSync(server, points, reason);
    }

    /** Стартовый пул техники сторон — бесплатно, на точки спавна их гаражей. */
    private static void spawnStartVehicles(MinecraftServer server, Scenario scenario) {
        scenario.sides().forEach((teamId, side) -> {
            for (String defId : side.startVehicles()) {
                if (!ru.liko.pjmbasemod.common.garage.GarageManager
                        .spawnStarterVehicle(server, teamId, defId)) {
                    Pjmbasemod.LOGGER.warn("Match: сценарий {} — не удалось выдать {} фракции {} "
                                    + "(нет в каталоге либо нет свободной точки спавна гаража)",
                            scenario.id(), defId, teamId);
                }
            }
        });
    }

    /**
     * Играет ли фракция в текущем раунде. Отличается от выбывания: выбывшая фракция раунд
     * начинала, а эта в нём не участвует вовсе — её не показывают в выборе стороны.
     */
    public static boolean isTeamPlaying(MinecraftServer server, String teamId) {
        Scenario scenario = scenario(server);
        return scenario == null || scenario.plays(teamId);
    }

    /** Участвует ли точка в текущем сценарии: выключенная не тикает и не считается в дренаже. */
    public static boolean isPointActive(MinecraftServer server, String pointId) {
        Scenario scenario = scenario(server);
        return scenario == null || scenario.points().isEmpty() || scenario.points().containsKey(pointId);
    }

    /** Сколько отбираемых точек участвует в сценарии — знаменатель условия победы Invasion. */
    private static int activePointCount(MinecraftServer server, Scenario scenario) {
        int count = 0;
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(server).entries()) {
            if (!isPointActive(server, entry.id)) continue;
            if (CapturePointManager.baseZoneOwner(server, entry) != null) continue;
            count++;
        }
        return count;
    }

    /**
     * Храповик Invasion: точка, взятая атакующим, обратно не отбирается. Вызывается из
     * {@code CapturePointManager} в момент завершённого захвата.
     */
    public static void onPointCaptured(MinecraftServer server, String pointId, String newOwner) {
        if (!isBattle(server)) return;
        Scenario scenario = scenario(server);
        if (scenario == null || !scenario.mode().isInvasion()) return;
        if (!newOwner.equals(scenario.attacker())) return;
        MatchSavedData.get(server).lockPoint(pointId);
    }

    /** Заперта ли точка храповиком — обороне её уже не вернуть. */
    public static boolean isPointRatcheted(MinecraftServer server, String pointId) {
        if (server == null || !Config.isMatchEnabled()) return false;
        return MatchSavedData.get(server).isPointLocked(pointId);
    }

    /** Длительность боя: сценарий переопределяет {@code match.battleMinutes}. */
    private static int battleMinutes(MinecraftServer server, MatchSavedData data) {
        Scenario scenario = ScenarioRegistry.get().get(data.scenarioId());
        return scenario != null && scenario.battleMinutes() > 0
                ? scenario.battleMinutes() : Config.getMatchBattleMinutes();
    }

    /** Принудительный финал раунда админом: победитель считается как по таймауту. */
    public static void endRoundByCommand(MinecraftServer server) {
        MatchSavedData data = MatchSavedData.get(server);
        if (data.phase() == MatchPhase.RESULTS) return;
        String winner = data.phase() == MatchPhase.BATTLE
                ? MatchRules.timeoutWinner(pointsByTeam(server, data),
                        data.heldSecondsByTeam(), data.ticketsByTeam())
                : null;
        finishRound(server, data, winner, "команда админа");
    }

    /** Финал раунда: RESULTS, очистка игроков/ралли/сущностей, перенос в лобби и итоги. */
    static void finishRound(MinecraftServer server, MatchSavedData data, String winner, String reason) {
        ru.liko.pjmbasemod.common.knockdown.KnockdownManager.closeForResults(server);
        CapturePointManager.setEnabled(server, false);
        data.setPhase(MatchPhase.RESULTS,
                System.currentTimeMillis() + Config.getMatchResultsSeconds() * 1000L);
        // И respawn, и cross-dimension телепорт открывают ReceivingLevelScreen. Поэтому сначала
        // делаем оба перехода, и только затем шлём RESULTS: иначе загрузочный экран затрёт итоги.
        MatchResultsSequence.enter(
                () -> stabilizeResultsPlayers(server, data),
                () -> clearPlayerInventoriesOnResults(server),
                () -> clearPlayerRolesOnResults(server),
                () -> sendAllToLobby(server),
                () -> {
                    ru.liko.pjmbasemod.common.rally.RallyManager.clearAll(server);
                    ru.liko.pjmbasemod.common.ammobag.AmmoBagManager.clearAll(server);
                },
                () -> clearEntitiesOnResults(server),
                () -> syncAll(server));

        String announcement = winner == null
                ? "Раунд окончен (" + reason + ") — без победителя."
                : "Раунд окончен (" + reason + "). Победитель: "
                        + Teams.displayName(server, winner) + ".";
        broadcast(server, announcement);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE, "матч: " + announcement);

        awardAndAnnounceResults(server, data, winner);
    }

    /** Все онлайн-игроки, включая creative и spectator, покидают поле сразу по окончании боя. */
    private static void sendAllToLobby(MinecraftServer server) {
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            ru.liko.pjmbasemod.common.dimension.LobbyService.sendToLobby(player);
        }
    }

    /**
     * Убирает всё с игроков на границе раунда, включая слоты Curios и предмет в курсоре
     * открытого контейнера. Делается до телепорта в лобби, чтобы боевой кит не пережил
     * смену измерения и не был виден на экране итогов.
     */
    private static void clearPlayerInventoriesOnResults(MinecraftServer server) {
        int cleared = 0;
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            clearPlayerInventory(player);
            cleared++;
        }
        ru.liko.pjmbasemod.common.death.DeathKeepService.clearAll();
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: при входе в RESULTS очищен инвентарь игроков " + cleared);
    }

    /**
     * Класс хранится отдельно от инвентаря. Стираем его на входе в RESULTS, а не после
     * таймера итогов: игрок не должен сохранить выбранную боевую роль до следующего раунда.
     */
    private static void clearPlayerRolesOnResults(MinecraftServer server) {
        RoleSavedData.get(server).clearAll();
        RoleService.syncAll(server);
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: при входе в RESULTS сброшены боевые классы");
    }

    private static void clearPlayerInventory(ServerPlayer player) {
        player.getInventory().clearContent();
        player.containerMenu.setCarried(ItemStack.EMPTY);
        for (String slotId : ru.liko.pjmbasemod.common.compat.CuriosCompat.slotIds(player)) {
            ru.liko.pjmbasemod.common.compat.CuriosCompat.clear(player, slotId, stack -> false);
        }
        ru.liko.pjmbasemod.common.death.DeathKeepService.clear(player.getUUID());
        player.containerMenu.broadcastChanges();
    }

    /** Поздний вход во время экрана итогов не должен вернуть игроку старый боевой кит. */
    public static void onPlayerLogin(ServerPlayer player) {
        if (player == null || !Config.isMatchEnabled()) return;
        MatchPhase phase = MatchSavedData.get(player.getServer()).phase();
        if (phase == MatchPhase.RESULTS) {
            clearPlayerInventory(player);
            ru.liko.pjmbasemod.common.dimension.LobbyService.sendToLobby(player);
            return;
        }
        if (MatchLifecycleRules.needsBaseSpawnAfterLogin(phase)) {
            pendingBaseSpawnsAfterLogin.add(player.getUUID());
        }
    }

    /**
     * Личный счёт → XP, затем адресная рассылка итогов.
     *
     * <p>Порядок обязателен: {@code xpBefore} снимается до начислений, иначе полоса на
     * экране итогов стартовала бы уже с конечного значения и анимации не было бы.</p>
     */
    private static void awardAndAnnounceResults(MinecraftServer server, MatchSavedData data,
                                                @Nullable String winner) {
        // Кандидаты собираются до рассылки итогов: список едет прямо в пакете.
        voteCandidates.clear();
        votes.clear();
        voteCandidates.addAll(candidatesFrom(data.rotationIndex()));
        List<MatchResultsPacket.ScenarioOption> candidates = voteOptions(voteCandidates);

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
                            List.copyOf(ladder), duration, candidates));
        }
    }

    // ------------------------------------------------- предпросмотр итогов

    /**
     * Экран итогов с выдуманными числами — `/pjm debug open match_results`. Раунд играть,
     * чтобы посмотреть на вёрстку трёх страниц, не нужно, а RESULTS длится `resultsSeconds`
     * и повторить его иначе нельзя.
     *
     * <p>Всё, что можно взять из мира, берётся из мира: фракции, их цвета и иконки, лестница
     * званий, текущий XP зрителя, живые ники онлайна. Выдуманы только счёт, K/D/захваты и
     * прибавка XP — иначе предпросмотр показывал бы вёрстку, но не то, как она наполняется.</p>
     *
     * <p>Прибавка подбирается так, чтобы пересечь ближайший порог звания: анимация подъёма по
     * лестнице — главное, ради чего этот экран и смотрят.</p>
     */
    public static MatchResultsPacket previewResults(ServerPlayer viewer) {
        MinecraftServer server = viewer.getServer();
        MatchSavedData data = MatchSavedData.get(server);
        Map<String, Integer> points = pointsByTeam(server, data);

        List<Config.ConfiguredTeam> configured = Teams.all();
        String viewerTeam = Teams.resolvePlayerTeamId(viewer);
        String winner = viewerTeam != null && !viewerTeam.isBlank() ? viewerTeam
                : (configured.isEmpty() ? "" : configured.get(0).id());

        List<MatchResultsPacket.TeamResult> teams = new java.util.ArrayList<>();
        for (int i = 0; i < configured.size(); i++) {
            String id = configured.get(i).id();
            int tickets = data.tickets(id);
            teams.add(new MatchResultsPacket.TeamResult(id, Teams.displayName(server, id),
                    Teams.color(server, id),
                    tickets > 0 ? tickets : Math.max(0, 180 - i * 70),
                    points.getOrDefault(id, Math.max(0, 3 - i)),
                    false));
        }

        // Топ-3 — отдельная страница с моделями игроков, поэтому строк нужно минимум три:
        // на пустом сервере добираем ботами, иначе смотреть там будет нечего.
        List<MatchResultsPacket.PlayerResult> rows = new java.util.ArrayList<>();
        List<ServerPlayer> online = server.getPlayerList().getPlayers();
        int score = 900;
        for (ServerPlayer player : online) {
            String team = teamOf(player);
            if (team.isBlank() && !configured.isEmpty()) team = configured.get(0).id();
            var rank = ru.liko.pjmbasemod.common.rank.RankRegistry.get()
                    .rankForXp(RankSavedData.get(server).xp(player.getUUID()));
            rows.add(new MatchResultsPacket.PlayerResult(player.getUUID(),
                    player.getGameProfile().getName(), team, Teams.color(server, team),
                    score, score / 100, Math.max(0, 9 - score / 120), score / 300,
                    rank.displayName(), rank.icon()));
            score = Math.max(50, score - 170);
        }
        var firstRank = ru.liko.pjmbasemod.common.rank.RankRegistry.get().rankForXp(0);
        for (int i = rows.size(); i < 3; i++) {
            String team = configured.isEmpty() ? "" : configured.get(i % configured.size()).id();
            rows.add(new MatchResultsPacket.PlayerResult(
                    UUID.nameUUIDFromBytes(("pjm-preview-" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    "Боец-" + (i + 1), team, Teams.color(server, team),
                    Math.max(50, 400 - i * 130), 4 - i, i + 1, i,
                    firstRank.displayName(), firstRank.icon()));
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

        int xpBefore = RankSavedData.get(server).xp(viewer.getUUID());
        int earned = 500;
        for (MatchResultsPacket.RankStep step : ladder) {
            if (step.minXp() > xpBefore) {
                earned = step.minXp() - xpBefore + 40;
                break;
            }
        }

        // Кандидаты — настоящие, из ротации, но состояние голосования не трогаем: предпросмотр
        // может открываться посреди боя, и обнулять им живые голоса нельзя.
        return new MatchResultsPacket(winner, Teams.displayName(server, winner),
                Teams.color(server, winner), List.copyOf(teams), List.copyOf(rows),
                xpBefore, earned, List.copyOf(ladder), Config.getMatchResultsSeconds(),
                voteOptions(candidatesFrom(data.rotationIndex())));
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
        if (server == null || !Config.isMatchEnabled() || teamId == null || teamId.isBlank()) return;
        MatchSavedData data = MatchSavedData.get(server);
        MatchTicketRules.Change change = MatchTicketRules.spend(
                data.phase(), data.tickets(teamId), amount, data.isEliminated(teamId));
        if (!change.changed()) return;

        data.setTickets(teamId, change.balance());
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: " + teamId + " −" + amount + " тикетов (" + reason + "), осталось "
                        + change.balance());
        // Выбывание — исход боя, а не подготовки: уйти в ноль на закупке в STAGING и вылететь
        // из раунда, не начав его, фракция не должна.
        if (change.eliminate()) eliminateTeam(server, data, teamId, "тикеты кончились");
    }

    /**
     * Живы ли тикеты прямо сейчас: пул существует со старта раунда, то есть уже в STAGING —
     * там фракция закупает технику в гараже, и списание обязано работать. Вне этих двух фаз
     * тикетов нет вовсе (LOBBY их обнуляет, RESULTS уже подвёл итог).
     */
    public static boolean ticketsLive(MinecraftServer server) {
        if (server == null || !Config.isMatchEnabled()) return false;
        return MatchTicketRules.live(MatchSavedData.get(server).phase());
    }

    /** Возврат тикетов (сорвавшаяся сборка гаража). */
    public static void refundTickets(MinecraftServer server, String teamId, int amount, String reason) {
        if (server == null || !Config.isMatchEnabled() || teamId == null || teamId.isBlank()) return;
        MatchSavedData data = MatchSavedData.get(server);
        MatchTicketRules.Change change = MatchTicketRules.refund(
                data.phase(), data.tickets(teamId), amount, data.isEliminated(teamId));
        if (!change.changed()) return;
        data.setTickets(teamId, change.balance());
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: " + teamId + " +" + amount + " тикетов (" + reason + ")");
    }

    /**
     * Можно ли игроку встать в эту фракцию прямо сейчас. Запрещена именно **смена** уже выбранной
     * стороны в фазе BATTLE: перебежчик к лидеру за секунду до конца забирал бы
     * {@code match.winnerXpBonus} ни за что, а его прежняя фракция теряла бы бойца безнаказанно.
     *
     * <p>Первый выбор в раунде разрешён всегда — иначе вошедший посреди боя не смог бы играть
     * вовсе. OP и админ в creative/обычном spectator гейт не видят: им сторону меняют по делу.
     * Но spectator, выданный матчем после выбывания, не является админским обходом.</p>
     */
    public static boolean canJoinTeam(ServerPlayer player, String targetTeamId) {
        if (player == null || player.getServer() == null || !Config.isMatchEnabled()) return true;
        if (player.hasPermissions(2) || player.isCreative()
                || (player.isSpectator() && !MatchSpectatorService.isManaged(player))) return true;
        // После дедлайна, но до отправки RESULTS, смена стороны всё ещё должна быть закрыта:
        // награды финала читают scoreboard этого же server tick.
        if (phase(player.getServer()) != MatchPhase.BATTLE) return true;
        String current = Teams.resolvePlayerTeamId(player);
        if (current == null || !Teams.isCombatTeam(current)) return true;
        return current.equals(targetTeamId);
    }

    public static boolean isTeamEliminated(MinecraftServer server, String teamId) {
        if (server == null || !Config.isMatchEnabled() || teamId == null || teamId.isBlank()) return false;
        return MatchSavedData.get(server).isEliminated(teamId);
    }

    /** Может ли фракция влиять на прогресс точки в текущем матче. */
    public static boolean canContestCapture(MinecraftServer server, String teamId) {
        if (server == null || teamId == null || !Teams.isCombatTeam(teamId)) return false;
        boolean enabled = Config.isMatchEnabled();
        return MatchLifecycleRules.canContestCapture(enabled,
                !enabled || isTeamPlaying(server, teamId),
                enabled && MatchSavedData.get(server).isEliminated(teamId));
    }

    /**
     * Гейт выбывшей фракции: в BATTLE её боец становится наблюдателем, а на границе нового
     * раунда получает прежний игровой режим. Проверка тика закрывает поздний вход, респавн,
     * рестарт и ручную смену режима после первоначального перевода.
     *
     * <p>В STAGING выбывшая сторона ещё остаётся в лобби: до сигнала к бою spectator дал бы
     * бесплатную разведку. Creative и обычного админского spectator матч под управление не
     * забирает.</p>
     */
    public static void onPlayerTick(ServerPlayer player) {
        if (player == null || player.getServer() == null || player.isRemoved()) return;

        MinecraftServer server = player.getServer();
        boolean matchEnabled = Config.isMatchEnabled();
        if (!matchEnabled) {
            MatchSpectatorService.reconcile(player, false, MatchPhase.LOBBY, false);
            String currentTeam = Teams.resolvePlayerTeamId(player);
            boolean hasCombatTeam = currentTeam != null && Teams.isCombatTeam(currentTeam);
            if (FactionSelectionRules.shouldReturnFromLobby(false, hasCombatTeam)
                    && player.level().dimension().equals(
                    ru.liko.pjmbasemod.common.dimension.PjmDimensions.LOBBY)) {
                ru.liko.pjmbasemod.common.dimension.LobbyService.returnToOverworld(player);
            }
            return;
        }

        MatchSavedData data = MatchSavedData.get(server);
        String team = Teams.resolvePlayerTeamId(player);
        boolean eliminated = team != null && data.isEliminated(team);

        // Для выбывшего позднего входа отложенный base-spawn больше не нужен: spectator сам
        // отправит его на базу перед включением режима наблюдателя.
        if (data.phase() == MatchPhase.BATTLE && eliminated) {
            pendingBaseSpawnsAfterLogin.remove(player.getUUID());
        }
        if (MatchSpectatorService.reconcile(player, true, data.phase(), eliminated)) return;

        if (player.isSpectator() || player.isCreative()) return;
        if (player.isDeadOrDying()) return;

        if (pendingBaseSpawnsAfterLogin.contains(player.getUUID())
                && spawnLateJoinerAtBase(server, data, player)) {
            pendingBaseSpawnsAfterLogin.remove(player.getUUID());
        }

        if (player.level().dimension() == ru.liko.pjmbasemod.common.dimension.PjmDimensions.LOBBY) {
            returnFromLobby(server, data, player);
            return;
        }
        if (data.phase() != MatchPhase.STAGING || !eliminated) return;

        ru.liko.pjmbasemod.common.dimension.LobbyService.sendToLobby(player);
        player.displayClientMessage(Component.translatable(
                "gui.pjmbasemod.match.faction_eliminated", Teams.displayName(server, team)), true);
    }

    /**
     * Зеркало гейта выбывших: боец живой фракции не должен зависнуть в лобби, пока идёт его
     * раунд. В лобби он оказывается не только по своей воле — раунд мог стартовать, пока он
     * был офлайн (телепорт на базу в {@code startRound} достаётся только тем, кто онлайн),
     * либо его занесло туда админским телепортом или прошлым выбыванием фракции.
     *
     * <p>Раз в секунду, а не каждый тик: без зоны базы телепорт не удастся, и долбиться в
     * него 20 раз в секунду незачем. В LOBBY и RESULTS молчит — там лобби и есть место игрока.</p>
     */
    private static void returnFromLobby(MinecraftServer server, MatchSavedData data, ServerPlayer player) {
        if (data.phase() != MatchPhase.BATTLE && data.phase() != MatchPhase.STAGING) return;
        if (player.tickCount % 20 != 0) return;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || !Teams.isCombatTeam(team) || data.isEliminated(team)) return;
        if (!ru.liko.pjmbasemod.common.basezone.BaseZoneManager.teleportToOwnBase(server, player)) return;
        // Неуязвимость ставит sendToLobby, и без снятия боец вернулся бы в бой бессмертным.
        player.setInvulnerable(false);
    }

    /**
     * Завершает отложенное перемещение игрока, вошедшего посреди раунда. Пока он не выбрал
     * боевую фракцию или у неё ещё нет зоны базы, запись оставляем: последующий тик повторит
     * попытку без привязки к небезопасному моменту {@code PlayerLoggedInEvent}.
     */
    private static boolean spawnLateJoinerAtBase(MinecraftServer server, MatchSavedData data,
                                                 ServerPlayer player) {
        if (!MatchLifecycleRules.needsBaseSpawnAfterLogin(data.phase())) return true;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || !Teams.isCombatTeam(team)) return false;
        if (data.isEliminated(team)) return true;
        return ru.liko.pjmbasemod.common.basezone.BaseZoneManager.teleportToOwnBase(server, player);
    }

    /**
     * Фракция выбыла: её точки в нейтраль, игроки становятся наблюдателями. Со
     * scoreboard-команды их не снимаем — иначе выбывание обходилось бы переходом в живую
     * фракцию.
     *
     * <p>Победителя здесь не решаем: если в этом же тике независимо выбывает и другая
     * фракция (другой сток — см. {@code spendTickets}), финал должен учитывать обе, а не
     * тот, что успел первым. Решение — единое, в {@link #onServerTick} после всех стоков тика.</p>
     */
    private static void eliminateTeam(MinecraftServer server, MatchSavedData data, String teamId,
                                      String cause) {
        data.eliminate(teamId);
        ru.liko.pjmbasemod.common.knockdown.KnockdownManager.closeEliminatedTeam(server, teamId);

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

        MatchSpectatorService.enterTeam(server, data, teamId);

        broadcast(server, "Фракция " + Teams.displayName(server, teamId) + " выбыла: " + cause + ".");
        PjmActionLogger.instance().logSubsystem(LogCategory.CAPTURE,
                "матч: выбыла фракция " + teamId + " (" + cause + ")");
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

    /**
     * Сток 1: смерть игрока. Списывается на смерть, а не на респавн — иначе «умер и вышел»
     * бесплатен.
     *
     * <p>Платится только в бою: пул живёт и в STAGING (там фракция закупает технику), но
     * падение с базы или пристрелка оружия в подготовке к раунду отношения не имеют.</p>
     *
     * <p>Смерти, за которые не платят вовсе — те, что боем не являются:
     * {@code pjmbasemod:base_zone} (заход в чужую базу карает сам себя) и административное
     * {@code /kill}. Тимкилл платится как обычная смерть: тикет стороне он стоит ровно
     * столько же, а бьёт по счёту убийцы отдельно.</p>
     */
    public static void onPlayerDeath(ServerPlayer victim, @Nullable net.minecraft.world.damagesource.DamageSource source) {
        if (victim == null || victim.getServer() == null) return;
        if (recording(victim)) {
            MatchSavedData.get(victim.getServer()).addDeath(victim.getUUID(),
                    victim.getGameProfile().getName(), teamOf(victim));
        }
        if (!isBattle(victim.getServer()) || isFreeDeath(source)) return;
        String team = Teams.resolvePlayerTeamId(victim);
        spendTickets(victim.getServer(), team, Config.getMatchTicketsPerDeath(), "смерть");
    }

    /** Небоевые смерти: своя механика мода и админский {@code /kill}. */
    private static boolean isFreeDeath(@Nullable net.minecraft.world.damagesource.DamageSource source) {
        return source != null
                && (source.is(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL)
                    || source.is(ru.liko.pjmbasemod.common.basezone.BaseZoneManager.BASE_ZONE_DAMAGE));
    }

    /**
     * Сток 1б: выход из игры в бою. Без него комбат-логаут дешевле смерти — вышедший не платит
     * тикет и уносит с собой точку, которую держал, а вернуться может через минуту.
     *
     * <p>Уже мёртвого не штрафуем повторно: за него заплатил {@link #onPlayerDeath}, а выход
     * с экрана смерти — обычное дело.</p>
     */
    public static void onPlayerLogout(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        pendingBaseSpawnsAfterLogin.remove(player.getUUID());
        // Голос за следующий сценарий уходит вместе с игроком: считать голоса тех, кого
        // на сервере уже нет, — значит дать вышедшим решать за оставшихся.
        if (votes.remove(player.getUUID()) != null) broadcastVotes(player.getServer());
        if (!isBattle(player.getServer())) return;
        if (player.isSpectator() || player.isCreative() || player.isDeadOrDying()) return;
        spendTickets(player.getServer(), Teams.resolvePlayerTeamId(player),
                Config.getMatchTicketsPerCombatLogout(), "выход из боя");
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
        // В Invasion дренажа нет вовсе: атакующий стартует с нулём точек и вытек бы за минуты
        // до первого захвата — отставание там не признак проигрыша, а условие задачи.
        Scenario scenario = scenario(server);
        if (scenario != null && scenario.mode().isInvasion()) return;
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
        if (server == null || !Config.isMatchEnabled()) return false;
        MatchSavedData data = MatchSavedData.get(server);
        return MatchLifecycleRules.battleOpen(
                data.phase(), data.phaseEndsAtMs(), System.currentTimeMillis());
    }

    /**
     * Держим ли игроков в лобби. В фазе LOBBY выбравший сторону остаётся на платформе до
     * старта раунда: поле боя ещё не расставлено, а выпущенный на базу игрок успевал бы
     * занять точки и растащить технику до начала. На базы всех разводит {@link #startRound}.
     *
     * <p>{@link #phase} при выключенных матчах отдаёт LOBBY, поэтому явный гейт по конфигу:
     * без матчей лобби — это только экран первого выбора, и держать в нём некого.</p>
     */
    public static boolean holdsInLobby(MinecraftServer server) {
        return Config.isMatchEnabled() && phase(server) == MatchPhase.LOBBY;
    }

    public static boolean isResults(MinecraftServer server) {
        return Config.isMatchEnabled() && phase(server) == MatchPhase.RESULTS;
    }

    /** Восстанавливает умерших на границе server tick. */
    private static void stabilizeResultsPlayers(MinecraftServer server, MatchSavedData data) {
        List<ServerPlayer> dead = new java.util.ArrayList<>();
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            if (MatchLifecycleRules.needsRecovery(data.phase(), player.isDeadOrDying())) {
                dead.add(player);
            }
        }
        // PlayerList.respawn мутирует список игроков, поэтому вызываем его после читающего прохода.
        for (ServerPlayer player : dead) {
            ru.liko.pjmbasemod.common.deploy.DeploymentService.respawnNow(player)
                    .setInvulnerable(false);
        }
    }

    /**
     * Гарантирует, что cross-dimension переход фазы работает с живыми экземплярами player.
     * Возвращает новые ссылки: переданный в {@code respawn} ServerPlayer больше невалиден.
     */
    private static List<ServerPlayer> ensureAlivePlayers(MinecraftServer server, boolean invulnerable) {
        List<ServerPlayer> players = new java.util.ArrayList<>();
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            ServerPlayer current = player;
            if (player.isDeadOrDying()) {
                current = ru.liko.pjmbasemod.common.deploy.DeploymentService.respawnNow(player);
            }
            current.setInvulnerable(invulnerable);
            players.add(current);
        }
        return players;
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
            if (!isPointActive(server, entry.id)) continue;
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
                player, buildSync(data, buildLines(server, data), buildPlayerScores(server, data), player));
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
        List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.PlayerScore> playerScores =
                buildPlayerScores(server, data);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ru.liko.pjmbasemod.common.network.PjmNetworking.sendToPlayer(
                    player, buildSync(data, lines, playerScores, player));
        }
    }

    /** Порядок строк — порядок объявления фракций в конфиге, чтобы HUD не прыгал. */
    private static List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.TeamLine>
            buildLines(MinecraftServer server, MatchSavedData data) {
        Map<String, Integer> points = pointsByTeam(server, data);
        List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.TeamLine> lines =
                new java.util.ArrayList<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            // Знаменатель полосы — стартовый пул именно этой фракции: сценарий раздаёт сторонам
            // разные пулы (в Invasion атака и оборона отличаются кратно), и общий
            // `match.startTickets` рисовал бы полосы, к их запасу отношения не имеющие.
            int startTickets = data.startTickets(team.id());
            if (startTickets <= 0) startTickets = Config.getMatchStartTickets();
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
            List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.PlayerScore> playerScores,
            ServerPlayer player) {
        long secondsLeft = data.phaseEndsAtMs() <= 0 ? 0
                : Math.max(0L, (data.phaseEndsAtMs() - System.currentTimeMillis()) / 1000L);
        String myTeam = Teams.resolvePlayerTeamId(player);
        Scenario scenario = ScenarioRegistry.get().get(data.scenarioId());

        String role = "";
        if (scenario != null && scenario.mode().isInvasion() && myTeam != null) {
            Scenario.Side side = scenario.side(myTeam);
            if (side != null) role = side.role();
        }
        return new ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket(
                true, data.phase().name(),
                (int) Math.min(Integer.MAX_VALUE, secondsLeft),
                myTeam == null ? "" : myTeam,
                lines,
                scenario == null ? "" : scenario.displayName(),
                scenario == null ? "" : scenario.mode().name().toLowerCase(java.util.Locale.ROOT),
                role,
                data.score(player.getUUID()),
                playerScores);
    }

    /** Общая для всех получателей часть TAB-табло, собираемая один раз за синхронизацию. */
    private static List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.PlayerScore>
    buildPlayerScores(MinecraftServer server, MatchSavedData data) {
        List<ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.PlayerScore> scores = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            scores.add(new ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket.PlayerScore(
                    player.getGameProfile().getName(), data.score(player.getUUID())));
        }
        return List.copyOf(scores);
    }
}
