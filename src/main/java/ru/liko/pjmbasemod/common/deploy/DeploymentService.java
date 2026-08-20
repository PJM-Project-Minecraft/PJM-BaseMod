package ru.liko.pjmbasemod.common.deploy;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.basezone.BaseZoneManager;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.DeploymentMarkerSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.DeploymentOptionsPacket;
import ru.liko.pjmbasemod.common.network.packet.DeploymentRejectedPacket;
import ru.liko.pjmbasemod.common.network.packet.DeploymentSelectPacket;
import ru.liko.pjmbasemod.common.radiospawn.RadioSpawnManager;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;
import ru.liko.pjmbasemod.common.rally.Rally;
import ru.liko.pjmbasemod.common.rally.RallyManager;
import ru.liko.pjmbasemod.common.rally.RallySavedData;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Единая точка развёртывания: игрок выбирает источник возрождения на экране смерти,
 * сервер проверяет задержку, сам инициирует респавн и в {@link PlayerEvent.PlayerRespawnEvent}
 * ставит игрока туда, куда тот выбрал.
 *
 * <p>Респавн инициирует именно сервер — иначе задержку возрождения на базе нельзя
 * проверить авторитетно: ванильный путь идёт от клиентского {@code player.respawn()},
 * и модифицированный клиент проходит его без ожидания.</p>
 *
 * <p>Состояние сессионное: выбор живёт от смерти до респавна, момент смерти — до него же.
 * Переживать рестарт тут нечему.</p>
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class DeploymentService {

    /** Запас поверх задержки возрождения перед авто-респавном, секунды. */
    private static final int AUTO_RESPAWN_GRACE_SECONDS = 30;

    /** Выбранная точка: игрок → (вид, идентификатор). Живёт до респавна. */
    private static final Map<UUID, Choice> PENDING = new ConcurrentHashMap<>();

    /** Момент смерти, мс — база отсчёта задержки возрождения. */
    private static final Map<UUID, Long> DEATH_AT = new ConcurrentHashMap<>();

    /**
     * Игроки, для которых база уже подставлена в сам ванильный респавн.
     * Нужно, чтобы {@link #onRespawn} не делал второй телепорт уже созданного
     * {@link ServerPlayer}: такой перенос оставлял chunk-tracking на ванильной точке.
     */
    private static final Set<UUID> BASE_POSITION_APPLIED = ConcurrentHashMap.newKeySet();

    private static int tickCounter;

    private DeploymentService() {}

    private record Choice(DeploymentKind kind, UUID id) {}

    // ---------------------------------------------------------------- жизненный цикл

    /**
     * Вызывается из {@code PjmServerEvents.onLivingDeath}. {@code putIfAbsent}, не {@code put}:
     * список вариантов пересылается раз в секунду, пока игрок мёртв, и безусловная запись
     * сдвигала бы момент смерти на каждой рассылке — гейт задержки не открылся бы никогда.
     */
    public static void markDeath(ServerPlayer victim) {
        if (victim == null) return;
        DEATH_AT.putIfAbsent(victim.getUUID(), System.currentTimeMillis());
    }

    /** Задержка возрождения для источника, секунды; 0 — не блокирует. */
    public static int delaySecondsFor(DeploymentKind kind) {
        if (!Config.isMatchEnabled()) return 0;
        return kind == DeploymentKind.BASE
                ? Config.getMatchRespawnDelaySecondsBase()
                : Config.getMatchRespawnDelaySecondsRadio();
    }

    /** Прошла ли задержка с момента смерти. Нет записи о смерти — считаем, что прошла. */
    private static boolean delayElapsed(ServerPlayer player, DeploymentKind kind) {
        int delay = delaySecondsFor(kind);
        if (delay <= 0) return true;
        Long diedAt = DEATH_AT.get(player.getUUID());
        return diedAt == null || System.currentTimeMillis() - diedAt >= delay * 1000L;
    }

    /**
     * Через сколько после смерти сервер возрождает сам, если игрок ничего не выбрал.
     * Считается от задержки возрождения, а не константой: при
     * {@code respawnDelaySeconds*} больше порога страховка срабатывала бы раньше,
     * чем игрок вообще получает право выбрать точку, и отменяла бы задержку.
     */
    private static long autoRespawnMillis() {
        int delay = Math.max(delaySecondsFor(DeploymentKind.BASE),
                delaySecondsFor(DeploymentKind.RADIO));
        return (Math.max(delay, 30) + AUTO_RESPAWN_GRACE_SECONDS) * 1000L;
    }

    /**
     * Обработчик {@code DeploymentSelectPacket}. Ранний выбор молча отбрасывается —
     * клиент гасит кнопку сам, и повторный клик придёт, когда отсчёт истечёт.
     */
    public static void select(ServerPlayer player, DeploymentKind kind, UUID id) {
        if (player == null || player.getServer() == null) return;
        if (kind == null || id == null) return;
        if (!player.isDeadOrDying()) return;
        if (!delayElapsed(player, kind)) return;
        if (!selectionAvailable(player, kind, id)) {
            DeploymentRejectedPacket rejected = new DeploymentRejectedPacket(kind.id());
            player.sendSystemMessage(rejected.message().copy().withStyle(ChatFormatting.RED));
            PjmNetworking.sendToPlayer(player, rejected);
            // Точка могла пропасть после последней секундной рассылки — сразу освежаем карту.
            sendOptions(player);
            return;
        }
        PENDING.put(player.getUUID(), new Choice(kind, id));
        respawnNow(player);
    }

    /** Проверяет именно текущий серверный список, чтобы скрытую/занятую точку нельзя было выбрать пакетом. */
    private static boolean selectionAvailable(ServerPlayer player, DeploymentKind kind, UUID id) {
        boolean offered = options(player, true).stream().anyMatch(entry ->
                entry.kind() == kind.id()
                        && entry.id().equals(id)
                        && entry.cooldownSeconds() <= 0);
        if (!offered || kind == DeploymentKind.BASE) return offered;

        MinecraftServer server = player.getServer();
        String team = Teams.resolvePlayerTeamId(player);
        if (server == null || team == null || team.isBlank()) return false;
        if (kind == DeploymentKind.RADIO) {
            return RadioSpawnManager.isValidCarrier(server, team, id);
        }

        Rally rally = RallySavedData.get(server).byId(id);
        return rally != null
                && rally.teamId().equals(team)
                && RallyManager.levelOf(server, rally) != null
                && RallyManager.available(server, rally);
    }

    /**
     * Серверный респавн — единственная точка для всех инициируемых сервером возрождений.
     * {@code PlayerList.respawn} возвращает НОВОГО {@code ServerPlayer}, но
     * {@code connection.player} НЕ перепривязывает — это обязанность вызывающего (ваниль
     * делает это в {@code handleClientCommand}). Без перепривязки соединение живёт на
     * удалённой мёртвой сущности: пакеты стрельбы/копания/взаимодействий обрабатываются
     * на ней, а клиентский PERFORM_RESPAWN потом респавнит её второй раз — в мире
     * появляются два игрока с одним UUID.
     */
    public static ServerPlayer respawnNow(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return player;
        ServerPlayer fresh = server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
        fresh.connection.player = fresh;
        return fresh;
    }

    /**
     * Страховка от зависания на экране смерти: пакет с выбором мог не дойти, а без респавна
     * игрок заперт навсегда. Через {@link #autoRespawnMillis()} сервер возрождает на базе сам.
     * Вызывается раз в секунду из {@code PjmServerEvents.onServerTick}.
     */
    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (++tickCounter % 20 != 0) return;
        long now = System.currentTimeMillis();
        long autoRespawnMillis = autoRespawnMillis();
        List<ServerPlayer> stuck = null;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            // Рассылка — только в этом, читающем проходе: экран развёртывания живёт до выбора
            // точки, и список должен дышать (носитель умер, снял рацию, отошла перезарядка).
            if (player.isDeadOrDying()) sendOptions(player);
            PjmNetworking.sendToPlayer(player,
                    new DeploymentMarkerSyncPacket(options(player, false)));
            if (!player.isDeadOrDying()) continue;
            Long diedAt = DEATH_AT.get(player.getUUID());
            if (diedAt == null || now - diedAt < autoRespawnMillis) continue;
            if (stuck == null) stuck = new ArrayList<>();
            stuck.add(player);
        }
        if (stuck == null) return;
        // Респавн вне обхода: PlayerList.respawn мутирует список игроков,
        // а getPlayers() отдаёт обёртку над ним — итератор бросил бы CME.
        for (ServerPlayer player : stuck) {
            PENDING.put(player.getUUID(), new Choice(DeploymentKind.BASE, DeploymentSelectPacket.NONE));
            respawnNow(player);
        }
    }

    /**
     * Подставляет базу в сам ванильный переход респавна до создания нового
     * {@link ServerPlayer}. Это даёт серверу сразу привязать chunk-tracking к базе, вместо
     * опасной цепочки «ванильный респавн → немедленный дальний телепорт».
     */
    @SubscribeEvent
    public static void onRespawnPosition(PlayerRespawnPositionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Choice choice = PENDING.get(player.getUUID());
        if (choice == null || choice.kind() != DeploymentKind.BASE) return;

        MinecraftServer server = player.getServer();
        if (server == null) return;
        BaseZoneManager.SpawnPos pos = BaseZoneManager.spawnPos(
                server, Teams.resolvePlayerTeamId(player));
        if (pos == null) return;

        event.setDimensionTransition(new DimensionTransition(
                pos.level(), new Vec3(pos.x(), pos.y(), pos.z()), Vec3.ZERO,
                player.getYRot(), player.getXRot(), DimensionTransition.DO_NOTHING));
        BASE_POSITION_APPLIED.add(player.getUUID());
    }

    /** Приоритет NORMAL: кит выдаётся в {@code PjmServerEvents.onRespawn} с LOWEST, уже на месте. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Момент смерти отработан: следующая смерть должна запомнить свой собственный,
        // а не унаследовать этот через putIfAbsent. Снимается до любых проверок ниже.
        DEATH_AT.remove(player.getUUID());
        Choice choice = PENDING.remove(player.getUUID());
        boolean basePositionApplied = BASE_POSITION_APPLIED.remove(player.getUUID());
        if (choice == null) return;
        if (choice.kind() == DeploymentKind.BASE && basePositionApplied) return;
        if (choice.kind() == DeploymentKind.RADIO && deployToRadio(player, choice.id())) return;
        if (choice.kind() == DeploymentKind.RALLY && deployToRally(player, choice.id())) return;
        deployToBase(player);
    }

    /** Возрождение на точке сбора. {@code false} — точка пропала, зовущий откатит на базу. */
    private static boolean deployToRally(ServerPlayer player, UUID rallyId) {
        MinecraftServer server = player.getServer();
        String team = Teams.resolvePlayerTeamId(player);
        if (server == null || team == null || team.isBlank()) return false;
        Rally rally = RallySavedData.get(server).byId(rallyId);
        if (rally == null || !rally.teamId().equals(team) || !RallyManager.available(server, rally)) {
            player.sendSystemMessage(Component.literal(
                    "Точка сбора недоступна — возрождение на базе.").withStyle(ChatFormatting.RED));
            return false;
        }
        ServerLevel level = RallyManager.levelOf(server, rally);
        if (level == null) return false;
        Vec3 spawn = findRallySpawn(level, player, rally);
        if (spawn == null) {
            player.sendSystemMessage(Component.literal(
                    "Возле точки сбора нет безопасного места — возрождение на базе.")
                    .withStyle(ChatFormatting.RED));
            return false;
        }
        player.teleportTo(level, spawn.x, spawn.y, spawn.z,
                player.getYRot(), player.getXRot());
        // Списываем только после успешного телепорта.
        RallyManager.consumeSpawn(server, rally);
        return true;
    }

    /** Ищет свободное место вокруг модели, а если его нет — безопасную верхнюю площадку. */
    @javax.annotation.Nullable
    private static Vec3 findRallySpawn(ServerLevel level, ServerPlayer player, Rally rally) {
        // Точка может быть в выгруженном чанке: загрузка нужна и для сущности, и для
        // реальной проверки блоков, иначе старый телепорт помещал игрока прямо в OBB.
        level.getChunkAt(BlockPos.containing(rally.position()));
        if (!(level.getEntity(rally.id()) instanceof RallyEntity entity)) return null;

        Vec3 origin = entity.position();
        // Entity-origin ралли поднят относительно пола на величину общего сдвига
        // Geo-модели/OBB. Игроку нужна реальная плоскость земли, иначе проверка
        // опоры смотрит в воздух и отвергает каждую боковую точку.
        double floorY = origin.y + RallyHitboxes.RALLY_RENDER_OFFSET_Y;
        Vec3 best = null;
        double bestDistanceSqr = Double.POSITIVE_INFINITY;
        for (int dy : new int[] {0, 1, -1}) {
            for (int dxStep = -8; dxStep <= 8; dxStep++) {
                for (int dzStep = -8; dzStep <= 8; dzStep++) {
                    double dx = dxStep * 0.5D;
                    double dz = dzStep * 0.5D;
                    double distanceSqr = dx * dx + dz * dz;
                    if (distanceSqr < 1.0D || distanceSqr > 16.0D) continue;
                    Vec3 candidate = new Vec3(origin.x + dx, floorY + dy, origin.z + dz);
                    if (!hasSafeRallySpawnSpace(level, player, entity, candidate, false)) continue;
                    double score = distanceSqr + Math.abs(dy) * 0.25D;
                    if (score < bestDistanceSqr) {
                        best = candidate;
                        bestDistanceSqr = score;
                    }
                }
            }
        }
        if (best != null) return best;

        AABB modelBounds = RallyHitboxes.modelBounds(origin, entity.getYRot());
        Vec3 onTop = new Vec3(modelBounds.getCenter().x, modelBounds.maxY + 0.03125D,
                modelBounds.getCenter().z);
        return hasSafeRallySpawnSpace(level, player, entity, onTop, true) ? onTop : null;
    }

    private static boolean hasSafeRallySpawnSpace(ServerLevel level, ServerPlayer player,
                                                  RallyEntity rally, Vec3 position,
                                                  boolean allowRallyTopAsSupport) {
        BlockPos support = BlockPos.containing(position.x, position.y - 0.01D, position.z);
        if (!allowRallyTopAsSupport
                && !level.getBlockState(support).isFaceSturdy(level, support, net.minecraft.core.Direction.UP)) {
            return false;
        }
        AABB playerBox = player.getDimensions(Pose.STANDING).makeBoundingBox(position);
        if (!level.noCollision(player, playerBox)) return false;
        if (RallyHitboxes.intersectsModel(playerBox, rally.position(), rally.getYRot())) return false;
        return !rally.hasAmmoPallet() || !RallyHitboxes.intersectsAmmoPallet(playerBox,
                rally.position().add(rally.ammoPalletOffset()), rally.getYRot());
    }

    /** Возрождение на рации. {@code false} — носитель отвалился, зовущий откатит на базу. */
    private static boolean deployToRadio(ServerPlayer player, UUID carrierId) {
        MinecraftServer server = player.getServer();
        String team = Teams.resolvePlayerTeamId(player);
        if (server == null || team == null || team.isBlank()) return false;
        if (!RadioSpawnManager.isValidCarrier(server, team, carrierId)) {
            player.sendSystemMessage(Component.literal(
                    "Рация недоступна — возрождение на базе.").withStyle(ChatFormatting.RED));
            return false;
        }
        ServerPlayer carrier = RadioSpawnManager.carrier(server, carrierId);
        if (carrier == null) return false;
        player.teleportTo(carrier.serverLevel(), carrier.getX(), carrier.getY(), carrier.getZ(),
                carrier.getYRot(), carrier.getXRot());
        RadioSpawnManager.markSpawned(server, player, carrierId);
        return true;
    }

    // ---------------------------------------------------------------- варианты развёртывания

    /**
     * Точки развёртывания для зрителя. {@code forDeathScreen} — список на экран смерти
     * (враг рядом убирает рацию из вариантов); иначе — маркеры на карту, где то же самое
     * показывается серым, а не исчезает.
     */
    public static List<DeploymentOptionsPacket.Entry> options(ServerPlayer viewer, boolean forDeathScreen) {
        List<DeploymentOptionsPacket.Entry> entries = new ArrayList<>();
        MinecraftServer server = viewer.getServer();
        String team = Teams.resolvePlayerTeamId(viewer);
        if (server == null) return entries;

        // Пустая команда здесь НЕ отсекается: игрок без фракции (ещё не выбрал, убит зоной базы
        // или падением) тоже попадает на экран развёртывания, и пустой список запер бы его так же.
        // Отдельная проверка не нужна — оба вызова ниже отсекают пустую команду сами:
        // spawnPos() вернёт null, activeCarriers() — пустой список. Не добавляй её обратно.
        //
        // Запись базы отдаётся ВСЕГДА: строки экрана развёртывания
        // берутся только отсюда, и без неё кликать было бы не по чему — игрок заперт на экране
        // смерти до страховки autoRespawnMillis(). Возрождение без зоны корректно откатывается
        // на ванильную точку в deployToBase, недостижимой была именно кнопка.
        //
        // Координаты берём у зоны, только если она в измерении зрителя: spawnPos() отдаёт первую
        // завершённую зону команды в ЛЮБОМ мире, и маркер «БАЗА» ложился бы на чужую карту по
        // координатам другого измерения — та же дыра, что эта задача закрыла для раций. Врать
        // маркером нельзя, поэтому запасной вариант — ванильная точка возрождения самого зрителя.
        // На сам респавн это не влияет: teleportToOwnBase ходит по уровню зоны и переносит верно.
        BaseZoneManager.SpawnPos base = BaseZoneManager.spawnPos(server, team);
        BlockPos basePos = base != null && base.level().dimension().equals(viewer.level().dimension())
                ? BlockPos.containing(base.x(), base.y(), base.z())
                : vanillaRespawnPos(viewer);
        entries.add(new DeploymentOptionsPacket.Entry(
                DeploymentKind.BASE.id(), DeploymentSelectPacket.NONE, "БАЗА", basePos, 0, -1));
        for (ServerPlayer carrier : RadioSpawnManager.activeCarriers(
                server, team, viewer, forDeathScreen, viewer.level().dimension())) {
            entries.add(new DeploymentOptionsPacket.Entry(
                    DeploymentKind.RADIO.id(), carrier.getUUID(),
                    carrier.getGameProfile().getName(), carrier.blockPosition(),
                    RadioSpawnManager.cooldownSeconds(server, carrier.getUUID()), -1));
        }
        // Выключенная подсистема не показывает уже стоящие точки: тик их не обрабатывает,
        // снести врагом их больше нельзя, и в списке они были бы бессмертной кнопкой.
        if (!Config.isRallyEnabled()) return entries;
        for (Rally rally : RallySavedData.get(server).ofTeam(team)) {
            if (!rally.dimension().equals(viewer.level().dimension().location().toString())) continue;
            boolean blocked = RallyManager.enemyNearby(server, rally);
            if (forDeathScreen && blocked) continue;
            entries.add(new DeploymentOptionsPacket.Entry(
                    DeploymentKind.RALLY.id(), rally.id(),
                    "Точка сбора", rally.pos(),
                    RallyManager.cooldownSeconds(server, rally), -1));
        }
        return entries;
    }

    /**
     * Ванильная точка возрождения зрителя — координаты метки «БАЗА», когда своей зоны нет
     * либо она в другом измерении. Кровать/якорь берём только из измерения зрителя, иначе
     * метка снова показала бы координаты чужого мира; иначе — мировой спавн его измерения.
     */
    private static BlockPos vanillaRespawnPos(ServerPlayer viewer) {
        BlockPos respawn = viewer.getRespawnPosition();
        if (respawn != null && viewer.getRespawnDimension().equals(viewer.level().dimension())) {
            return respawn;
        }
        return viewer.serverLevel().getSharedSpawnPos();
    }

    /** Варианты на экран смерти. Зовётся при смерти и раз в секунду, пока игрок мёртв. */
    public static void sendOptions(ServerPlayer victim) {
        PjmNetworking.sendToPlayer(victim, new DeploymentOptionsPacket(options(victim, true)));
    }

    /** Возрождение на базе. Нет зоны у фракции — оставляем ванильную точку. */
    private static void deployToBase(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        if (!BaseZoneManager.teleportToOwnBase(server, player)) {
            player.sendSystemMessage(Component.literal(
                    "У вашей фракции нет зоны базы — возрождение на точке мира.")
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    /** Сброс сессии между раундами. */
    public static void clearSession() {
        PENDING.clear();
        DEATH_AT.clear();
        BASE_POSITION_APPLIED.clear();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
        DEATH_AT.remove(event.getEntity().getUUID());
        BASE_POSITION_APPLIED.remove(event.getEntity().getUUID());
    }
}
