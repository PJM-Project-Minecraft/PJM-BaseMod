package ru.liko.pjmbasemod.common.tutorial;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.capturepoint.CapturePoint;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointSavedData;
import ru.liko.pjmbasemod.common.entity.QuartermasterEntity;
import ru.liko.pjmbasemod.common.garage.GarageTerminalSavedData;
import ru.liko.pjmbasemod.common.garage.GarageTerminalSettings;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.QuartermasterSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.TutorialActionPacket;
import ru.liko.pjmbasemod.common.network.packet.TutorialSyncPacket;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.voice.VoicechatBridge;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Линейная цепочка обучающих заданий. Шаг засчитывается по факту действия — вызовом
 * {@link #complete(ServerPlayer, TutorialStep)} из существующих менеджеров.
 *
 * <p>{@link #targetFor(ServerPlayer, TutorialStep)} — единственный источник правды о <b>позиции</b>
 * цели: где рисовать маркер и от чего считать дистанцию. На вопрос «существует ли цель вообще»
 * он не отвечает — {@code null} у него значит лишь «нет рядом» (другое измерение, дальше
 * {@link #SEARCH_RADIUS}). Автопропуск ({@link #shouldAutoSkip}) спрашивает реестры напрямую.</p>
 */
public final class TutorialManager {

    /** Как часто пересчитываются цель и автопропуск. Достаточно редко, чтобы не считать каждый тик. */
    private static final long TICK_INTERVAL_MS = 10_000L;
    /** Радиус поиска цели вокруг игрока — дальше маркер бесполезен, а обход дороже. */
    private static final double SEARCH_RADIUS = 512.0;

    private static long nextTickMs = 0L;
    /** Последний отправленный игроку синк — пакет уходит только при фактическом изменении. */
    private static final Map<UUID, TutorialSyncPacket> lastSync = new ConcurrentHashMap<>();

    /** Как часто пересобирается список кладовщиков для карты. */
    private static final long QUARTERMASTER_INTERVAL_MS = 5_000L;
    private static long nextQuartermasterMs = 0L;
    private static final Map<UUID, QuartermasterSyncPacket> lastQuartermasters = new ConcurrentHashMap<>();
    /**
     * Результат последнего обхода — общий для слоя карты и для вопроса «есть ли кладовщик
     * в мире вообще» (автопропуск). {@code null} — обхода ещё не было.
     */
    @Nullable
    private static volatile List<QuartermasterRecord> quartermasters = null;

    private TutorialManager() {}

    // ── прогресс ──

    @Nullable
    public static TutorialStep currentStep(ServerPlayer player) {
        if (player == null || player.getServer() == null) return null;
        int index = TutorialSavedData.get(player.getServer()).stepIndex(player.getUUID());
        return TutorialStep.byIndex(index);
    }

    /**
     * Засчитывает шаг. Идемпотентно и безопасно к вызову из любого места: срабатывает только
     * если {@code step} — ровно текущий шаг игрока. Пройденные игнорируются, будущие тоже
     * (цепочка линейная, перескоков нет).
     */
    public static void complete(ServerPlayer player, TutorialStep step) {
        if (!Config.isTutorialEnabled() || player == null || step == null) return;
        if (player.getServer() == null) return;
        if (currentStep(player) != step) return;
        advance(player, step, true);
    }

    /** Обработка C→S: подтверждение клиентского шага или ручной пропуск. */
    public static void handleAction(ServerPlayer player, TutorialActionPacket packet) {
        if (!Config.isTutorialEnabled() || player == null || player.getServer() == null) return;
        TutorialStep step = currentStep(player);
        if (step == null || step.ordinal() != packet.stepIndex()) return;
        // Клиент подтверждает только свои шаги: серверные засчитываются хуками, не пакетом.
        if (!packet.skip() && step != TutorialStep.MAP) return;
        advance(player, step, !packet.skip());
    }

    /** Сдвигает цепочку на шаг вперёд. {@code reward = false} — пропуск, XP не начисляется. */
    private static void advance(ServerPlayer player, TutorialStep step, boolean reward) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        TutorialSavedData.get(server).setStepIndex(player.getUUID(), step.ordinal() + 1);
        if (reward && Config.getTutorialStepXp() > 0) {
            RankService.addXp(player, Config.getTutorialStepXp(), "tutorial");
        }
        if (reward) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.tutorial.step_done",
                    Component.translatable(step.titleKey())), true);
        }
        syncTo(player);
    }

    /**
     * Сброс цепочки на первый шаг (для {@code /pjm tutorial restart}).
     * Маска подсказок намеренно не трогается: подсказка одноразовая навсегда, а не за проход.
     */
    public static void restart(MinecraftServer server, UUID playerId) {
        if (server == null || playerId == null) return;
        TutorialSavedData.get(server).setStepIndex(playerId, 0);
        lastSync.remove(playerId);
        ServerPlayer online = server.getPlayerList().getPlayer(playerId);
        if (online != null) syncTo(online);
    }

    /** Отмечает обучение пройденным (для {@code /pjm tutorial finish}). */
    public static void finish(MinecraftServer server, UUID playerId) {
        if (server == null || playerId == null) return;
        TutorialSavedData.get(server).setStepIndex(playerId, TutorialStep.DONE_INDEX);
        ServerPlayer online = server.getPlayerList().getPlayer(playerId);
        if (online != null) syncTo(online);
    }

    // ── синхронизация ──

    public static void syncTo(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        TutorialSyncPacket packet = build(player);
        TutorialSyncPacket previous = lastSync.get(player.getUUID());
        if (packet.equals(previous)) return;
        lastSync.put(player.getUUID(), packet);
        PjmNetworking.sendToPlayer(player, packet);
    }

    private static TutorialSyncPacket build(ServerPlayer player) {
        int index = TutorialSavedData.get(player.getServer()).stepIndex(player.getUUID());
        TutorialStep step = TutorialStep.byIndex(index);
        if (!Config.isTutorialEnabled() || step == null) {
            return new TutorialSyncPacket(TutorialStep.DONE_INDEX, false, "", 0, 0);
        }
        BlockPos target = targetFor(player, step);
        if (target == null) return new TutorialSyncPacket(index, false, "", 0, 0);
        return new TutorialSyncPacket(index, true,
                player.serverLevel().dimension().location().toString(), target.getX(), target.getZ());
    }

    public static void onPlayerLogin(ServerPlayer player) {
        syncTo(player);
    }

    public static void onPlayerLogout(ServerPlayer player) {
        if (player != null) {
            lastSync.remove(player.getUUID());
            lastQuartermasters.remove(player.getUUID());
        }
    }

    // ── тик: автопропуск и пересчёт цели ──

    public static void onServerTick(MinecraftServer server) {
        if (server == null || !Config.isTutorialEnabled()) return;
        long now = System.currentTimeMillis();
        if (now < nextTickMs) return;
        nextTickMs = now + TICK_INTERVAL_MS;

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            TutorialStep step = currentStep(player);
            if (step == null) continue;
            // Шаг «постой в зоне точки» считается здесь, а не в CapturePointManager: тот тик
            // отключается расписанием окон захвата, и вне окна шаг был невыполним.
            if (step == TutorialStep.CAPTURE && insideCapturePoint(player)) {
                advance(player, step, true);
                continue;
            }
            if (shouldAutoSkip(player, step)) {
                advance(player, step, false);
                continue;
            }
            syncTo(player);
        }
    }

    /**
     * Автопропуск: шаг снимается, если цели нет в мире вообще — это не то же самое, что
     * «цели нет рядом». Близость — вопрос маркера ({@link #targetFor}); здесь спрашиваем
     * реестры, иначе игрок в лобби молча терял бы половину цепочки.
     */
    private static boolean shouldAutoSkip(ServerPlayer player, TutorialStep step) {
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        return switch (step) {
            case RADIO -> !VoicechatBridge.isPresent();
            case WAREHOUSE -> noQuartermasterFor(player);
            case GARAGE -> GarageTerminalSavedData.get(server).all().isEmpty();
            case CAPTURE -> CapturePointSavedData.get(server).entries().stream()
                    .noneMatch(entry -> entry.vertices.size() >= 3);
            default -> false;
        };
    }

    /** Нет ли во всём мире ни одного кладовщика, доступного команде игрока. */
    private static boolean noQuartermasterFor(ServerPlayer player) {
        List<QuartermasterRecord> scan = quartermasters;
        // Обхода ещё не было (сервер только поднялся) — не судим, дождёмся первого.
        if (scan == null) return false;
        String team = Teams.resolvePlayerTeamId(player);
        return scan.stream().noneMatch(record -> record.visibleTo(team));
    }

    /**
     * Стоит ли игрок в полигоне любой точки захвата своего измерения. Условия «внутри» — как у
     * боевого счётчика ({@code CapturePointManager.countPlayersInside}): живой, не спектатор,
     * не креатив, то же измерение. Правила захвата (владелец, союзники, sequential-гейт) сюда
     * не тащим: шаг про «постоять в зоне», а не про бой.
     */
    private static boolean insideCapturePoint(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isCreative()) return false;
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        String dim = player.serverLevel().dimension().location().toString();
        int x = (int) Math.floor(player.getX());
        int z = (int) Math.floor(player.getZ());
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(server).entries()) {
            if (entry.vertices.size() < 3 || !dim.equals(entry.dimension)) continue;
            if (CapturePoint.contains(entry.vertices, x, z)) return true;
        }
        return false;
    }

    // ── кладовщики на карте (постоянный слой, к обучению не привязан) ──

    /**
     * Рассылает игрокам позиции доступных им кладовщиков.
     *
     * <p>ponytail: обход видит только загруженные чанки — кладовщик в выгруженном тылу временно
     * пропадёт с карты. Если всплывёт на практике: держать реестр позиций в
     * {@code WarehouseSettingsSavedData}, обновляя его при спавне и смерти NPC.</p>
     */
    public static void tickQuartermasters(MinecraftServer server) {
        if (server == null) return;
        // Обход нужен и слою карты, и автопропуску шага СКЛАД; выключены оба — не ходим.
        if (!Config.isTutorialQuartermastersOnMap() && !Config.isTutorialEnabled()) return;
        long now = System.currentTimeMillis();
        if (now < nextQuartermasterMs) return;
        nextQuartermasterMs = now + QUARTERMASTER_INTERVAL_MS;

        // Собираем всех живых кладовщиков по измерениям один раз, затем фильтруем на игрока.
        List<QuartermasterRecord> found = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            String dim = level.dimension().location().toString();
            for (QuartermasterEntity npc : level.getEntities(PjmEntities.QUARTERMASTER.get(), e -> e.isAlive())) {
                found.add(new QuartermasterRecord(dim, npc.blockPosition(),
                        npc.hasCustomName() ? npc.getName().getString() : "",
                        npc.getTeamRestriction()));
            }
        }
        quartermasters = List.copyOf(found);

        if (!Config.isTutorialQuartermastersOnMap()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            String team = Teams.resolvePlayerTeamId(player);
            List<QuartermasterSyncPacket.Entry> visible = new ArrayList<>();
            for (QuartermasterRecord record : found) {
                if (!record.visibleTo(team)) continue;
                visible.add(new QuartermasterSyncPacket.Entry(record.dim(), record.pos().getX(),
                        record.pos().getZ(), record.label()));
            }
            QuartermasterSyncPacket packet = new QuartermasterSyncPacket(List.copyOf(visible));
            if (packet.equals(lastQuartermasters.get(player.getUUID()))) continue;
            lastQuartermasters.put(player.getUUID(), packet);
            PjmNetworking.sendToPlayer(player, packet);
        }
    }

    /** Снимок кладовщика до фильтрации по команде получателя. */
    private record QuartermasterRecord(String dim, BlockPos pos, String label, String restriction) {
        boolean visibleTo(@Nullable String team) {
            return accessible(restriction, team);
        }
    }

    // ── цель шага ──

    /**
     * Позиция цели шага в измерении игрока или {@code null}, если поблизости её нет.
     *
     * <p>У негеографических шагов (фракция, карта, отряд, рация, убийство) всегда {@code null}.
     * Это ответ только про маркер: на автопропуск {@code null} не влияет.</p>
     */
    @Nullable
    public static BlockPos targetFor(ServerPlayer player, TutorialStep step) {
        if (player == null || player.getServer() == null || step == null || !step.geographic()) return null;
        return switch (step) {
            case WAREHOUSE -> nearestQuartermaster(player);
            case GARAGE -> nearestGarageTerminal(player);
            case CAPTURE -> nearestCapturePoint(player);
            default -> null;
        };
    }

    @Nullable
    private static BlockPos nearestQuartermaster(ServerPlayer player) {
        String team = Teams.resolvePlayerTeamId(player);
        ServerLevel level = player.serverLevel();
        AABB box = player.getBoundingBox().inflate(SEARCH_RADIUS);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (QuartermasterEntity npc : level.getEntitiesOfClass(QuartermasterEntity.class, box,
                npc -> npc.isAlive() && accessible(npc.getTeamRestriction(), team))) {
            double dist = npc.distanceToSqr(player);
            if (dist < bestDist) {
                bestDist = dist;
                best = npc.blockPosition();
            }
        }
        return best;
    }

    /** Кладовщик без ограничения по команде доступен всем; с ограничением — только своей. */
    private static boolean accessible(@Nullable String restriction, @Nullable String team) {
        return restriction == null || restriction.isBlank()
                || (team != null && restriction.equals(Teams.normalize(team)));
    }

    @Nullable
    private static BlockPos nearestGarageTerminal(ServerPlayer player) {
        String dim = player.serverLevel().dimension().location().toString();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        // ponytail: берём любой терминал в измерении, без проверки прав на конкретный гараж —
        // новичку нужен ближайший, а отказ по правам он увидит на месте. Если начнёт путать —
        // фильтровать по GaragePermissions.
        for (GarageTerminalSettings settings : GarageTerminalSavedData.get(player.getServer()).all()) {
            if (!dim.equals(settings.dimension())) continue;
            double dist = settings.terminalPos().distSqr(player.blockPosition());
            if (dist < bestDist) {
                bestDist = dist;
                best = settings.terminalPos();
            }
        }
        return best;
    }

    @Nullable
    private static BlockPos nearestCapturePoint(ServerPlayer player) {
        String dim = player.serverLevel().dimension().location().toString();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (CapturePointSavedData.Entry entry : CapturePointSavedData.get(player.getServer()).entries()) {
            if (!dim.equals(entry.dimension) || entry.vertices.size() < 3) continue;
            CapturePoint.Vertex center = CapturePoint.centroid(entry.vertices);
            BlockPos pos = new BlockPos(center.x(), player.blockPosition().getY(), center.z());
            double dist = pos.distSqr(player.blockPosition());
            if (dist < bestDist) {
                bestDist = dist;
                best = pos;
            }
        }
        return best;
    }
}
