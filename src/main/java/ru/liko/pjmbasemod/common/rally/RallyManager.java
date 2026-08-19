package ru.liko.pjmbasemod.common.rally;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.init.PjmSounds;
import ru.liko.pjmbasemod.common.squad.Squad;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Точки сбора отрядов. Точку ставит только лидер; возрождений у неё бесконечно,
 * но после каждого действует общий 15-секундный КД. Враг в радиусе восьми блоков
 * только блокирует возрождение — саму точку он должен уничтожить оружием или взрывом.
 */
public final class RallyManager {

    public static final int SPAWN_COOLDOWN_SECONDS = 15;
    public static final int DESTROY_RALLY_XP = 300;
    public static final double ENEMY_BLOCK_RADIUS = 8.0D;
    private static final long RELOCATE_WINDOW_TICKS = 2L * 60L * 20L;
    private static final long EXPIRED_WINDOW_COOLDOWN_TICKS = 10L * 60L * 20L;
    private static final long DESTROYED_COOLDOWN_TICKS = 5L * 60L * 20L;

    private static int tickCounter;

    private RallyManager() {}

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
        BlockPos pos = player.blockPosition();
        if (!hasPlacementSpace(level, pos, player.getYRot())) {
            deny(player, "Недостаточно свободного места для точки сбора (3 × 1 × 2 блока).");
            return;
        }

        RallySavedData data = RallySavedData.get(server);
        long nowTick = server.overworld().getGameTime();
        armExpiredRelocationCooldowns(data, nowTick);
        if (!data.canPlace(player.getUUID(), nowTick)) {
            deny(player, "Точку сбора можно поставить через "
                    + secondsLeft(data.placementCooldownUntil(player.getUUID()), nowTick) + " с.");
            return;
        }

        // Одна точка на отряд. Переставить её можно только автору и только в первые две минуты.
        Rally previous = data.ofSquad(team, squad.id());
        if (previous != null) {
            if (previous.ownerId() != null && !previous.ownerId().equals(player.getUUID())) {
                deny(player, "Эту точку сбора может переставить только лидер, который её поставил.");
                return;
            }
            if (previous.ownerId() != null && !RallyRules.canRelocate(nowTick, previous.relocateUntilTick())) {
                armExpiredRelocationCooldown(data, previous, nowTick);
                // 10 минут уже прошли: разрешаем новую постановку, которая заменит старую точку.
                // До этого момента data.canPlace выше вернул бы false и отдал отсчёт КД.
            }
        }

        // Новая сущность создаётся до записи, но добавляется после неё: иначе её первый tick
        // увидит отсутствие записи и сочтёт себя осиротевшей.
        RallyEntity entity = PjmEntities.RALLY.get().create(level);
        if (entity == null) return;
        if (previous != null) removeRally(server, data, previous);

        entity.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, player.getYRot(), 0F);
        entity.yRotO = player.getYRot();
        data.put(new Rally(entity.getUUID(), team, squad.id(),
                level.dimension().location().toString(), pos, player.getUUID(),
                nowTick + RELOCATE_WINDOW_TICKS));
        level.addFreshEntity(entity);
        level.playSound(null, pos, PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
        broadcastToTeam(server, team, "Отряд " + squad.callsign() + " развернул точку сбора.");
    }

    /** Удаление через старую кнопку больше не даёт обойти окно перестановки. */
    public static void handleRemove(ServerPlayer player) {
        deny(player, "Точка сбора переставляется через «Установить точку» в первые две минуты.");
    }

    /** У ралли нет ручного действия: спавны не ограничены и пополнять точку нечем. */
    public static void handleInteract(ServerPlayer player, UUID rallyId) {
        // Оставлен как точка совместимости для контекстного взаимодействия.
    }

    /** Точный занятый объём модели: 3 ширина × 1 длина × 2 высота, ориентирован по взгляду лидера. */
    private static boolean hasPlacementSpace(ServerLevel level, BlockPos pos, float yaw) {
        Direction facing = Direction.fromYRot(yaw);
        boolean alongX = facing.getAxis() == Direction.Axis.X;
        double centerX = pos.getX() + 0.5D;
        double centerZ = pos.getZ() + 0.5D;
        double halfX = alongX ? 0.5D : 1.5D;
        double halfZ = alongX ? 1.5D : 0.5D;
        AABB volume = new AABB(centerX - halfX, pos.getY(), centerZ - halfZ,
                centerX + halfX, pos.getY() + 2.0D, centerZ + halfZ);
        return level.noCollision(volume);
    }

    private static int secondsLeft(long untilTick, long nowTick) {
        long left = untilTick - nowTick;
        return left <= 0L ? 0 : (int) Math.ceil(left / 20.0D);
    }

    private static void deny(ServerPlayer player, String reason) {
        player.sendSystemMessage(Component.literal(reason).withStyle(ChatFormatting.RED));
    }

    private static void broadcastToTeam(MinecraftServer server, String team, String message) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (team.equals(Teams.resolvePlayerTeamId(player))) {
                player.sendSystemMessage(Component.literal(message).withStyle(ChatFormatting.GREEN));
            }
        }
    }

    /** Измерение записи; {@code null} — мир не загружен. */
    @Nullable
    public static ServerLevel levelOf(MinecraftServer server, Rally rally) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(rally.dimension())) return level;
        }
        return null;
    }

    /** Принимает только выстрелы и взрывы; союзник не может повредить свою точку. */
    public static boolean acceptsDamage(MinecraftServer server, UUID rallyId, DamageSource source) {
        Rally rally = RallySavedData.get(server).byId(rallyId);
        if (rally == null || (!isProjectile(source) && !isExplosion(source))) return false;
        Entity attacker = source.getEntity();
        return !(attacker instanceof ServerPlayer player
                && rally.teamId().equals(Teams.resolvePlayerTeamId(player)));
    }

    /** Снести точку из её {@link RallyEntity}: 5-минутный КД получает именно поставивший её игрок. */
    public static void destroyByDamage(MinecraftServer server, UUID rallyId, DamageSource source) {
        RallySavedData data = RallySavedData.get(server);
        Rally rally = data.byId(rallyId);
        if (rally == null) return;
        if (rally.ownerId() != null) {
            data.startDestroyedCooldown(rally.ownerId(),
                    server.overworld().getGameTime() + DESTROYED_COOLDOWN_TICKS);
        }
        if (source.getEntity() instanceof ServerPlayer attacker) {
            ru.liko.pjmbasemod.common.rank.RankService.addXp(attacker, DESTROY_RALLY_XP, "rally_destroy");
        }
        removeRally(server, data, rally);
        broadcastToTeam(server, rally.teamId(), "Точка сбора уничтожена противником.");
    }

    private static boolean isProjectile(DamageSource source) {
        return source.is(DamageTypeTags.IS_PROJECTILE) || source.getDirectEntity() instanceof Projectile;
    }

    /** Подхватывает ванильные теги и типы взрывов SBW/WarBorn, не помеченные ванильным тегом. */
    private static boolean isExplosion(DamageSource source) {
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return true;
        ResourceLocation typeId = source.typeHolder().unwrapKey().map(key -> key.location()).orElse(null);
        if (typeId != null && "superbwarfare".equals(typeId.getNamespace())) {
            String path = typeId.getPath();
            return path.contains("explosion") || path.contains("mine");
        }
        Entity direct = source.getDirectEntity();
        return direct != null && direct.getType().builtInRegistryHolder().key().location()
                .getNamespace().equals("warbornexplosives");
    }

    private static void removeRally(MinecraftServer server, RallySavedData data, Rally rally) {
        ServerLevel level = levelOf(server, rally);
        if (level != null && level.getEntity(rally.id()) instanceof RallyEntity entity) entity.discard();
        data.remove(rally.id());
    }

    /** Раз в секунду закрывает истёкшие двухминутные окна и запускает их 10-минутные КД. */
    public static void onServerTick(MinecraftServer server) {
        if (server == null || !Config.isRallyEnabled() || ++tickCounter % 20 != 0) return;
        RallySavedData data = RallySavedData.get(server);
        long nowTick = server.overworld().getGameTime();
        armExpiredRelocationCooldowns(data, nowTick);
        data.prunePlacementCooldowns(nowTick);
    }

    private static void armExpiredRelocationCooldowns(RallySavedData data, long nowTick) {
        for (Rally rally : data.all()) armExpiredRelocationCooldown(data, rally, nowTick);
    }

    private static void armExpiredRelocationCooldown(RallySavedData data, Rally rally, long nowTick) {
        if (rally.ownerId() == null || rally.relocationCooldownApplied()
                || RallyRules.canRelocate(nowTick, rally.relocateUntilTick())) return;
        data.startExpiredWindowCooldown(rally.ownerId(), nowTick + EXPIRED_WINDOW_COOLDOWN_TICKS);
        rally.setRelocationCooldownApplied(true);
        data.markDirty();
    }

    /** Живой противник в радиусе восьми блоков блокирует спавн, но не уничтожает ралли. */
    public static boolean enemyNearby(MinecraftServer server, Rally rally) {
        ServerLevel level = levelOf(server, rally);
        return level != null && Teams.enemyNearby(level, rally.pos().getX() + 0.5D,
                rally.pos().getY(), rally.pos().getZ() + 0.5D, rally.teamId(), ENEMY_BLOCK_RADIUS);
    }

    public static int cooldownSeconds(MinecraftServer server, Rally rally) {
        return secondsLeft(rally.readyAtTick(), server.overworld().getGameTime());
    }

    public static boolean available(MinecraftServer server, Rally rally) {
        return Config.isRallyEnabled() && RallyRules.available(cooldownSeconds(server, rally), enemyNearby(server, rally));
    }

    /** Вызывается после успешного телепорта. Ралли не расходуется, только получает 15-секундный КД. */
    public static void consumeSpawn(MinecraftServer server, Rally rally) {
        rally.setReadyAtTick(server.overworld().getGameTime() + SPAWN_COOLDOWN_SECONDS * 20L);
        RallySavedData.get(server).markDirty();
    }

    /** Сброс раунда/выключение подсистемы: точки и персональные КД больше не нужны. */
    public static void clearAll(MinecraftServer server) {
        RallySavedData data = RallySavedData.get(server);
        for (Rally rally : java.util.List.copyOf(data.all())) removeRally(server, data, rally);
        data.clearAll();
    }
}
