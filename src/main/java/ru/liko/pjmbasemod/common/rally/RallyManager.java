package ru.liko.pjmbasemod.common.rally;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.basezone.BaseZoneSavedData;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.init.PjmSounds;
import ru.liko.pjmbasemod.common.kit.KitManager;
import ru.liko.pjmbasemod.common.squad.Squad;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Точки сбора отрядов. Ставит лидер отряда, возрождается вся фракция; одна точка
 * на отряд, новая сносит старую. Точка исчерпывается счётчиком возрождений и
 * сносится противником, простоявшим рядом.
 *
 * <p>Тик идёт по записям {@link RallySavedData}, а не по сущностям в мире: врага
 * без загруженного чанка не бывает, так что проверка ничего не теряет и не требует
 * держать чанк загруженным.</p>
 */
public final class RallyManager {

    private static int tickCounter;

    private RallyManager() {}

    // ---------------------------------------------------------------- постановка

    /** Обработчик {@code PlaceRallyPacket}. */
    public static void handlePlace(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;
        if (!Config.isRallyEnabled()) {
            deny(player, "Точки сбора отключены.");
            return;
        }
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return;

        Squad squad = SquadManager.squadOf(player);
        if (squad == null || !SquadManager.isSquadLeader(player)) {
            deny(player, "Точку сбора ставит только лидер отряда.");
            return;
        }
        if (!player.onGround() || player.isPassenger() || player.isInWater()) {
            deny(player, "Точку сбора можно поставить только стоя на земле.");
            return;
        }

        ServerLevel level = player.serverLevel();
        String dim = level.dimension().location().toString();
        BlockPos pos = player.blockPosition();
        if (BaseZoneSavedData.get(server).findZoneAt(dim, pos) != null) {
            deny(player, "В зоне базы точку сбора не поставить.");
            return;
        }
        if (enemyNearPos(level, pos, team)) {
            deny(player, "Рядом противник — точку сбора не поставить.");
            return;
        }

        RallySavedData data = RallySavedData.get(server);
        int minDistance = Config.getRallyMinDistance();
        for (Rally other : data.ofTeam(team)) {
            if (other.squadId() == squad.id()) continue;
            if (!other.dimension().equals(dim)) continue;
            if (RallyRules.tooClose(pos.getX(), pos.getZ(), other.pos().getX(), other.pos().getZ(), minDistance)) {
                deny(player, "Слишком близко к другой точке сбора (минимум " + minDistance + " блоков).");
                return;
            }
        }

        // Одна точка на отряд: старая уходит вместе с сущностью.
        Rally previous = data.ofSquad(team, squad.id());
        if (previous != null) removeRally(server, data, previous);

        // Сущность конструируется первой — её UUID становится идентификатором записи, — но
        // в мир добавляется ПОСЛЕДНЕЙ: её tick сносит себя, если записи ещё нет, и обратный
        // порядок убил бы точку в первый же тик.
        RallyEntity entity = PjmEntities.RALLY.get().create(level);
        if (entity == null) return;
        entity.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, player.getYRot(), 0F);
        entity.yRotO = player.getYRot();

        data.put(new Rally(entity.getUUID(), team, squad.id(), dim, pos, Config.getRallySpawns()));
        level.addFreshEntity(entity);
        level.playSound(null, pos, PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
        broadcastToTeam(server, team, "Отряд " + squad.callsign() + " развернул точку сбора.");
    }

    /** Обработчик снятия точки из radial-меню. */
    public static void handleRemove(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;

        String team = Teams.resolvePlayerTeamId(player);
        Squad squad = SquadManager.squadOf(player);
        boolean hasTeam = team != null && !team.isBlank();
        boolean leader = squad != null && SquadManager.isSquadLeader(player);
        if (!RallyRules.canManage(Config.isRallyEnabled(), hasTeam, squad != null, leader)) {
            if (!Config.isRallyEnabled()) {
                deny(player, "Точки сбора отключены.");
            } else if (!hasTeam) {
                deny(player, "Ты не состоишь во фракции.");
            } else {
                deny(player, "Убирать точку сбора может только лидер отряда.");
            }
            return;
        }

        RallySavedData data = RallySavedData.get(server);
        Rally rally = data.ofSquad(team, squad.id());
        if (rally == null) {
            deny(player, "У отряда нет точки сбора.");
            return;
        }

        ServerLevel level = levelOf(server, rally);
        if (level != null) {
            level.playSound(null, rally.pos(), PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 0.8F, 0.7F);
        }
        removeRally(server, data, rally);
        broadcastToTeam(server, team, "Лидер отряда " + squad.callsign() + " убрал точку сбора.");
    }

    /**
     * ПКМ по сущности ралли. Лидер отряда сначала получает возможность продлить именно свою
     * точку на последнем использовании; во всех остальных случаях союзник пополняет боезапас.
     */
    public static void handleInteract(ServerPlayer player, UUID rallyId) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || rallyId == null) return;
        if (!Config.isRallyEnabled()) {
            deny(player, "Точки сбора отключены.");
            return;
        }

        Rally rally = RallySavedData.get(server).byId(rallyId);
        if (rally == null) return;

        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || !team.equals(rally.teamId())) {
            deny(player, "Пополняться можно только у точки сбора своей фракции.");
            return;
        }

        Squad squad = SquadManager.squadOf(player);
        boolean ownsRally = squad != null && squad.id() == rally.squadId();
        if (ownsRally && SquadManager.isSquadLeader(player)
                && RallyRules.canRenew(rally.remainingSpawns())) {
            renew(server, rally, squad);
            return;
        }

        int replenished = KitManager.refillAmmo(player);
        if (replenished > 0) {
            player.displayClientMessage(Component.literal("Боеприпасы пополнены: +" + replenished)
                    .withStyle(ChatFormatting.GREEN), true);
        } else {
            player.displayClientMessage(Component.literal("Боеприпасы уже полные или нет места в инвентаре.")
                    .withStyle(ChatFormatting.YELLOW), true);
        }
    }

    private static void renew(MinecraftServer server, Rally rally, Squad squad) {
        rally.setRemainingSpawns(Config.getRallySpawns());
        rally.setReadyAtTick(0L);
        RallySavedData.get(server).markDirty();

        ServerLevel level = levelOf(server, rally);
        if (level != null) {
            level.playSound(null, rally.pos(), PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 1.0F, 1.15F);
        }
        broadcastToTeam(server, rally.teamId(), "Лидер отряда " + squad.callsign()
                + " продлил точку сбора: возрождения восстановлены.");
    }

    /** Живой противник рядом с точкой; отбор общий с рациями — см. {@link Teams#enemyNearby}. */
    private static boolean enemyNearPos(ServerLevel level, BlockPos pos, String team) {
        return Teams.enemyNearby(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
                team, Config.getRallyEnemyBlockRadius());
    }

    private static void deny(ServerPlayer player, String reason) {
        player.sendSystemMessage(Component.literal(reason).withStyle(ChatFormatting.RED));
    }

    private static void broadcastToTeam(MinecraftServer server, String team, String message) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (team.equals(Teams.resolvePlayerTeamId(p))) {
                p.sendSystemMessage(Component.literal(message).withStyle(ChatFormatting.GREEN));
            }
        }
    }

    // ---------------------------------------------------------------- сущность

    /** Измерение записи; {@code null} — мир не загружен (переименовали дименшен). */
    @Nullable
    public static ServerLevel levelOf(MinecraftServer server, Rally rally) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(rally.dimension())) return level;
        }
        return null;
    }

    /**
     * Снести и запись, и сущность. Сущность ищется точечно: {@code Rally.id()} и есть её UUID.
     * Сущность в выгруженном чанке не найдётся — запись всё равно удаляется, а осиротевшая
     * сущность снесёт себя сама при загрузке чанка (см. {@code RallyEntity.tick}). Убрать её
     * иначе нельзя: сущности выгруженного чанка не существует в памяти.
     */
    private static void removeRally(MinecraftServer server, RallySavedData data, Rally rally) {
        ServerLevel level = levelOf(server, rally);
        if (level != null && level.getEntity(rally.id()) instanceof RallyEntity entity) {
            entity.discard();
        }
        data.remove(rally.id());
    }

    // ---------------------------------------------------------------- тик

    /** Раз в секунду: присутствие врага, снос простоявшим врагом. */
    public static void onServerTick(MinecraftServer server) {
        if (server == null || !Config.isRallyEnabled()) return;
        if (++tickCounter % 20 != 0) return;

        RallySavedData data = RallySavedData.get(server);
        int destroySeconds = Config.getRallyEnemyDestroySeconds();
        List<Rally> doomed = new ArrayList<>();
        for (Rally rally : data.all()) {
            boolean enemy = enemyNearby(server, rally);
            // markDirty не зовём: enemySeconds сознательно не сохраняется (см. Rally.save),
            // и метить хранилище грязным раз в секунду значило бы переписывать его вхолостую.
            rally.setEnemySeconds(RallyRules.accumulateEnemySeconds(rally.enemySeconds(), enemy));
            if (RallyRules.destroyedByEnemy(rally.enemySeconds(), destroySeconds)) doomed.add(rally);
        }
        for (Rally rally : doomed) {
            removeRally(server, data, rally);
            broadcastToTeam(server, rally.teamId(), "Точка сбора уничтожена противником.");
        }
    }

    /** Живой противник в радиусе блокировки от точки. */
    public static boolean enemyNearby(MinecraftServer server, Rally rally) {
        ServerLevel level = levelOf(server, rally);
        return level != null && enemyNearPos(level, rally.pos(), rally.teamId());
    }

    // ---------------------------------------------------------------- возрождение

    public static int cooldownSeconds(MinecraftServer server, Rally rally) {
        long left = rally.readyAtTick() - server.overworld().getGameTime();
        return left <= 0 ? 0 : (int) Math.ceil(left / 20.0);
    }

    public static boolean available(MinecraftServer server, Rally rally) {
        // Выключенная подсистема не тикает, значит стоящие точки уже нечем снести — оставить их
        // при этом возрождающими было бы хуже, чем не выключать её вовсе.
        if (!Config.isRallyEnabled()) return false;
        return RallyRules.available(rally.remainingSpawns(), cooldownSeconds(server, rally),
                enemyNearby(server, rally));
    }

    /**
     * Списание возрождения. Зовётся ПОСЛЕ успешного телепорта: отменённый откатом на базу
     * выбор не должен съедать возрождение.
     */
    public static void consumeSpawn(MinecraftServer server, Rally rally) {
        RallySavedData data = RallySavedData.get(server);
        rally.setRemainingSpawns(rally.remainingSpawns() - 1);
        rally.setReadyAtTick(server.overworld().getGameTime() + Config.getRallyCooldownSeconds() * 20L);
        if (rally.remainingSpawns() <= 0) {
            // removeRally метит хранилище грязным сам (RallySavedData.remove).
            removeRally(server, data, rally);
            broadcastToTeam(server, rally.teamId(), "Точка сбора исчерпана.");
            return;
        }
        // Оба сеттера выше меняют сохраняемые поля, а до хранилища не достают — метим вручную.
        data.markDirty();
    }

    /** Снести все точки: сброс раунда или выключение подсистемы. */
    public static void clearAll(MinecraftServer server) {
        RallySavedData data = RallySavedData.get(server);
        for (Rally rally : new ArrayList<>(data.all())) removeRally(server, data, rally);
        data.clearAll();
    }
}
