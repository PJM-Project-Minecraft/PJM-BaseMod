package ru.liko.pjmbasemod.common.rally;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.init.PjmSounds;
import ru.liko.pjmbasemod.common.kit.KitManager;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.RallyPlacementHintPacket;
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

    /** Sends the authoritative placement cooldown when the leader opens the radial rally menu. */
    public static void handleMenuStatus(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) return;
        RallySavedData data = RallySavedData.get(server);
        long nowTick = server.overworld().getGameTime();
        armExpiredRelocationCooldowns(data, nowTick);
        PjmNetworking.sendToPlayer(player, new ru.liko.pjmbasemod.common.network.packet.RallyMenuStatusPacket(
                secondsLeft(data.placementCooldownUntil(player.getUUID()), nowTick)));
    }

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
        Vec3 position = new Vec3(player.getX(), player.getY(), player.getZ());
        if (!hasPlacementSpace(level, position, player.getYRot())) {
            Vec3 suggested = nearestPlacement(level, position, player.getYRot());
            if (suggested == null) {
                player.displayClientMessage(Component.literal("Нет свободной площадки")
                        .withStyle(ChatFormatting.RED), true);
            } else {
                showPlacementHint(player, suggested, player.getYRot());
            }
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

        entity.moveTo(position.x, position.y, position.z, player.getYRot(), 0F);
        entity.yRotO = player.getYRot();
        entity.setAmmoPalletOffset(nearestAmmoPalletOffset(level, position, player.getYRot()));
        data.put(new Rally(entity.getUUID(), team, squad.id(),
                level.dimension().location().toString(), position, player.getUUID(),
                nowTick + RELOCATE_WINDOW_TICKS));
        level.addFreshEntity(entity);
        level.playSound(null, position.x, position.y, position.z, PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
        broadcastToTeam(server, team, "Отряд " + squad.callsign() + " развернул точку сбора.");
    }

    /** Удаление через старую кнопку больше не даёт обойти окно перестановки. */
    public static void handleRemove(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null) {
            deny(player, "Сервер недоступен.");
            return;
        }
        // Find the nearest rally owned by this player within 5 blocks.
        RallySavedData data = RallySavedData.get(server);
        Rally nearest = null;
        double nearestDist = Double.POSITIVE_INFINITY;
        for (Rally rally : data.all()) {
            if (!java.util.Objects.equals(rally.ownerId(), player.getUUID())) continue;
            ServerLevel level = levelOf(server, rally);
            if (level == null) continue;
            double dist = rally.position().distanceToSqr(player.position());
            if (dist <= 25.0 && dist < nearestDist) {
                nearest = rally;
                nearestDist = dist;
            }
        }
        if (nearest == null) {
            deny(player, "Рядом нет вашей точки сбора.");
            return;
        }
        removeRally(server, data, nearest);
        player.displayClientMessage(Component.literal("Точка сбора убрана.").withStyle(
                net.minecraft.ChatFormatting.GREEN), true);
    }

    /** Пополнение БК из поддона ралли. */
    public static void handleInteract(ServerPlayer player, UUID rallyId) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || rallyId == null) return;
        RallySavedData data = RallySavedData.get(server);
        Rally rally = data.byId(rallyId);
        if (rally == null) return;
        ServerLevel level = levelOf(server, rally);
        if (level == null || !(level.getEntity(rallyId) instanceof RallyEntity entity)) return;
        if (!entity.hasAmmoPallet()) {
            player.displayClientMessage(Component.literal("У этой точки сбора нет поддона с БК.")
                    .withStyle(net.minecraft.ChatFormatting.YELLOW), true);
            return;
        }
        int replenished = KitManager.refillAmmo(player);
        if (replenished <= 0) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.full_or_no_space")
                    .withStyle(net.minecraft.ChatFormatting.YELLOW), true);
            return;
        }
        player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.replenished",
                replenished, 999).withStyle(net.minecraft.ChatFormatting.GREEN), true);
        level.playSound(null, entity.blockPosition(), net.minecraft.sounds.SoundEvents.BUNDLE_INSERT,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 1.05F);
    }

    /** Проверяет каждый куб модели ралли индивидуально — с небольшим зазором, чтобы
     *  не блокировать места, где модель лишь касается края блока. */
    private static boolean hasPlacementSpace(ServerLevel level, Vec3 position, float yaw) {
        for (RallyHitboxes.ModelCube cube : RallyHitboxes.rallyCubes()) {
            AABB box = cube.obb(position, yaw).bounds();
            // Inflate slightly so tiny float-precision overlaps don't cause false rejections.
            AABB check = box.inflate(-0.05);
            if (!level.noCollision(check)) return false;
        }
        return true;
    }

    private static AABB placementBounds(Vec3 position, float yaw) {
        return RallyHitboxes.modelBounds(position, yaw);
    }

    /** Ближайшая свободная площадка: сначала на уровне игрока, потом на 1 блок выше. */
    @Nullable
    private static Vec3 nearestPlacement(ServerLevel level, Vec3 origin, float yaw) {
        for (int dy : new int[] {0, 1}) {
            Vec3 best = null;
            double bestDistanceSqr = Double.POSITIVE_INFINITY;
            // Start from the player's exact position (0,0) and spiral outward.
            // Step 0.5 blocks, radius 6 blocks.
            for (double offsetX = 0.0; offsetX <= 6.0; offsetX += 0.5) {
                for (double offsetZ = -6.0; offsetZ <= 6.0; offsetZ += 0.5) {
                    // Check all 4 quadrants at this radius
                    double[][] signs = {{offsetX, offsetZ}, {-offsetX, offsetZ}, {offsetX, -offsetZ}, {-offsetX, -offsetZ}};
                    for (double[] s : signs) {
                        double dx = s[0], dz = s[1];
                        double distanceSqr = dx * dx + dz * dz;
                        if (distanceSqr > 36.0) continue;
                        Vec3 candidate = new Vec3(origin.x + dx, origin.y + dy, origin.z + dz);
                        BlockPos support = BlockPos.containing(candidate.x, candidate.y - 0.01, candidate.z);
                        if (hasPlacementSpace(level, candidate, yaw)
                                && level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)
                                && distanceSqr < bestDistanceSqr) {
                            best = candidate;
                            bestDistanceSqr = distanceSqr;
                        }
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    /** Клиентский круг показывает место, в котором должна стоять модель ралли. */
    private static void showPlacementHint(ServerPlayer player, Vec3 position, float yaw) {
        // Это не контур модели, а точная метка позиции ног игрока: Ø 0.5 блока.
        PjmNetworking.sendToPlayer(player, new RallyPlacementHintPacket(
                position.x, position.y, position.z, 0.25F, 100));
        player.displayClientMessage(Component.literal("Встань в отмеченный круг для установки точки сбора.")
                .withStyle(ChatFormatting.GREEN), true);
    }

    /** Ищет ближайшее место для декоративного поддона, не пересекающее блоки и модель ралли. */
    @Nullable
    private static Vec3 nearestAmmoPalletOffset(ServerLevel level, Vec3 rallyCenter, float yaw) {
        Vec3 best = null;
        double bestDistanceSqr = Double.POSITIVE_INFINITY;
        // Поддон не обязан стоять в центре соседнего блока. Шаг в четверть блока
        // находит свободные участки у края модели, которые прежняя сетка пропускала.
        final double step = 0.25D;
        final int radiusSteps = 20; // 5 блоков от ралли
        for (int dxStep = -radiusSteps; dxStep <= radiusSteps; dxStep++) {
            for (int dzStep = -radiusSteps; dzStep <= radiusSteps; dzStep++) {
                if (dxStep == 0 && dzStep == 0) continue;
                double x = rallyCenter.x + dxStep * step;
                double z = rallyCenter.z + dzStep * step;
                for (int dy : new int[] {0, -1, 1}) {
                    double y = rallyCenter.y + dy;
                    BlockPos support = BlockPos.containing(x, y - 0.01D, z);
                    if (!level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) continue;
                    Vec3 palletOrigin = new Vec3(x, y, z);
                    // Проверяем каждый реальный куб поддона и ралли. Общий AABB здесь давал
                    // ложный отказ даже когда между деталями модели оставалось место.
                    if (RallyHitboxes.ammoPalletFits(level, palletOrigin, yaw)
                            && !RallyHitboxes.rallyIntersectsAmmoPallet(rallyCenter, palletOrigin, yaw)) {
                        Vec3 offset = new Vec3(x - rallyCenter.x, y - rallyCenter.y, z - rallyCenter.z);
                        double distanceSqr = offset.lengthSqr();
                        if (distanceSqr < bestDistanceSqr) {
                            bestDistanceSqr = distanceSqr;
                            best = offset;
                        }
                    }
                }
            }
        }
        return best;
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
        return level != null && Teams.enemyNearby(level, rally.position().x,
                rally.position().y, rally.position().z, rally.teamId(), ENEMY_BLOCK_RADIUS);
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
