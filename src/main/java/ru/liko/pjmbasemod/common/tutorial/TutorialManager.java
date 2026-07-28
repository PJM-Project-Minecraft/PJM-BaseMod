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
 * <p>{@link #targetFor(ServerPlayer, TutorialStep)} — единственный источник правды о цели шага.
 * Он используется дважды: для маркера на карте и для автопропуска. Отдельной логики
 * «доступен ли шаг» не существует: вернул {@code null} у географического шага — шага в этом
 * мире нет, он снимается.</p>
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

    /** Полный сброс прогресса и маски подсказок (для {@code /pjm tutorial restart}). */
    public static void restart(MinecraftServer server, UUID playerId) {
        if (server == null || playerId == null) return;
        TutorialSavedData.get(server).clearPlayer(playerId);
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
            if (shouldAutoSkip(player, step)) {
                advance(player, step, false);
                continue;
            }
            syncTo(player);
        }
    }

    /**
     * Автопропуск: шаг снимается, если цели физически нет в мире. Только для географических
     * шагов плюс отдельный случай рации — без Simple Voice Chat шаг невыполним в принципе.
     */
    private static boolean shouldAutoSkip(ServerPlayer player, TutorialStep step) {
        if (step == TutorialStep.RADIO) return !VoicechatBridge.isPresent();
        return step.geographic() && targetFor(player, step) == null;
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
        if (server == null || !Config.isTutorialQuartermastersOnMap()) return;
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
            return restriction == null || restriction.isBlank()
                    || (team != null && restriction.equals(Teams.normalize(team)));
        }
    }

    // ── цель шага ──

    /**
     * Позиция цели шага в измерении игрока или {@code null}, если цели нет.
     *
     * <p>У негеографических шагов (фракция, карта, отряд, рация, убийство) всегда {@code null} —
     * это норма, автопропуску они не подлежат.</p>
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
                npc -> npc.isAlive() && accessible(npc, team))) {
            double dist = npc.distanceToSqr(player);
            if (dist < bestDist) {
                bestDist = dist;
                best = npc.blockPosition();
            }
        }
        return best;
    }

    /** Кладовщик без ограничения по команде доступен всем; с ограничением — только своей. */
    public static boolean accessible(QuartermasterEntity npc, @Nullable String team) {
        String restriction = npc.getTeamRestriction();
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
