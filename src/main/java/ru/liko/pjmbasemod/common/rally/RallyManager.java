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
import ru.liko.pjmapi.api.explosion.BlastSpec;
import ru.liko.pjmapi.api.explosion.Explosions;
import ru.liko.pjmapi.api.fx.Particles;
import ru.liko.pjmapi.api.math.Falloff;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.init.PjmSounds;
import ru.liko.pjmbasemod.common.kit.KitManager;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.RallyPlacementHintPacket;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.squad.Squad;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Точки сбора отрядов. Точку ставит только лидер; возрождений у неё бесконечно,
 * но после каждого действует общий 15-секундный КД. Враг рядом блокирует спавн и
 * может запустить 30-секундный подрыв; союзник останавливает его, но не сбрасывает остаток.
 */
public final class RallyManager {

    public static final int SPAWN_COOLDOWN_SECONDS = 15;
    public static final int DESTROY_RALLY_XP = 300;
    public static final double ENEMY_BLOCK_RADIUS = 8.0D;
    private static final long RELOCATE_WINDOW_TICKS = 2L * 60L * 20L;
    private static final long EXPIRED_WINDOW_COOLDOWN_TICKS = 10L * 60L * 20L;
    private static final long DESTROYED_COOLDOWN_TICKS = 5L * 60L * 20L;
    private static final double PLACEMENT_HINT_TOLERANCE = 0.20D;
    private static final long PLACEMENT_HINT_LIFETIME_TICKS = 100L;

    private static int tickCounter;
    /** Последняя серверная подсказка: она же является авторитетной точкой повторной постановки. */
    private static final Map<UUID, PlacementHint> PLACEMENT_HINTS = new HashMap<>();
    private static final Map<UUID, AmmoPalletPlacementHint> AMMO_PALLET_HINTS = new HashMap<>();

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
        if (squad == null || !isSquadCommander(player)) {
            deny(player, "Точку сбора ставит только командир отделения.");
            return;
        }
        if (!player.onGround() || player.isPassenger() || player.isInWater()) {
            deny(player, "Точку сбора можно поставить только стоя на земле.");
            return;
        }

        ServerLevel level = player.serverLevel();
        long nowTick = server.overworld().getGameTime();
        // Не оставляем якорь модели на дробной координате ног: при обычном FOV это
        // выглядело как случайная постановка у края блока. Центрируем именно модель,
        // а не её GeoJSON-origin, который может быть смещён от визуального центра.
        PlannedPlacement placement = hintedPlacement(player, level, nowTick);
        if (placement == null) {
            Vec3 directPosition = placementOriginForModelCenter(blockCenterAt(player.position()), player.getYRot());
            placement = planPlacement(level, directPosition, player.getYRot());
        }
        if (placement == null) {
            PlannedPlacement suggested = nearestPlacement(level, player.position(), player.getYRot());
            if (suggested == null) {
                player.displayClientMessage(Component.literal("Нет места для точки сбора")
                        .withStyle(ChatFormatting.RED), true);
            } else {
                showPlacementHint(player, level, suggested, nowTick);
            }
            return;
        }

        RallySavedData data = RallySavedData.get(server);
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

        entity.moveTo(placement.rallyPosition.x, placement.rallyPosition.y, placement.rallyPosition.z,
                placement.yaw, 0F);
        entity.yRotO = placement.yaw;
        entity.markBoxFloorAligned();
        entity.setOwnerId(player.getUUID());
        Rally placed = new Rally(entity.getUUID(), team, squad.id(),
                level.dimension().location().toString(), placement.rallyPosition, player.getUUID(),
                nowTick + RELOCATE_WINDOW_TICKS);
        data.put(placed);
        entity.syncFromRally(placed);
        level.addFreshEntity(entity);
        // Старая точка остаётся, пока новая не была записана и добавлена в мир. После
        // успешной новой постановки она удаляется автоматически.
        if (previous != null) removeRally(server, data, previous);
        PLACEMENT_HINTS.remove(player.getUUID());
        level.playSound(null, placement.rallyPosition.x, placement.rallyPosition.y, placement.rallyPosition.z,
                PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
    }

    /** Places an independent ammo pallet with the same model-aware world checks as a rally. */
    public static void handlePlaceAmmoPallet(ServerPlayer player) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || !Config.isRallyEnabled()) return;
        if (Teams.resolvePlayerTeamId(player) == null || !isSquadCommander(player)) {
            deny(player, "Поддон с БК ставит только командир отделения.");
            return;
        }
        if (!player.onGround() || player.isPassenger() || player.isInWater()) {
            deny(player, "Поддон с БК можно поставить только стоя на земле.");
            return;
        }

        ServerLevel level = player.serverLevel();
        long nowTick = server.overworld().getGameTime();
        Vec3 placement = hintedAmmoPalletPlacement(player, level, nowTick);
        if (placement == null) {
            Vec3 direct = ammoPalletOriginForModelCenter(blockCenterAt(player.position()), player.getYRot());
            placement = RallyHitboxes.ammoPalletFits(level, direct, player.getYRot()) ? direct : null;
        }
        if (placement == null) {
            Vec3 suggested = nearestAmmoPalletPlacement(level, player.position(), player.getYRot());
            if (suggested == null) {
                player.displayClientMessage(Component.literal("Нет места для поддона БК")
                        .withStyle(ChatFormatting.RED), true);
            } else {
                showAmmoPalletHint(player, level, suggested, player.getYRot(), nowTick);
            }
            return;
        }

        RallyEntity entity = PjmEntities.RALLY.get().create(level);
        if (entity == null) return;
        float yaw = player.getYRot();
        entity.moveTo(placement.x, placement.y, placement.z, yaw, 0F);
        entity.yRotO = yaw;
        entity.markStandaloneAmmoPallet();
        level.addFreshEntity(entity);
        AMMO_PALLET_HINTS.remove(player.getUUID());
        level.playSound(null, placement.x, placement.y, placement.z,
                PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 0.8F, 1.1F);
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

    /** Удаление из контекстного взаимодействия: только конкретная точка и только её автор. */
    public static void handleRemove(ServerPlayer player, UUID rallyId) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || rallyId == null) return;
        Rally rally = RallySavedData.get(server).byId(rallyId);
        if (rally == null || !player.getUUID().equals(rally.ownerId())) {
            deny(player, "Убрать точку сбора может только поставивший её игрок.");
            return;
        }
        ServerLevel level = levelOf(server, rally);
        if (level == null || !(level.getEntity(rallyId) instanceof RallyEntity entity)
                || !player.canInteractWithEntity(entity.getBoundingBox(), 1.0D)) {
            deny(player, "Подойди ближе к своей точке сбора.");
            return;
        }
        removeRally(server, RallySavedData.get(server), rally);
        player.displayClientMessage(Component.literal("Точка сбора убрана.")
                .withStyle(ChatFormatting.GREEN), true);
    }

    /** Враг запускает или возобновляет сохранённый 30-секундный подрыв. */
    public static void handleSabotageStart(ServerPlayer player, UUID rallyId) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || rallyId == null) return;
        RallySavedData data = RallySavedData.get(server);
        Rally rally = data.byId(rallyId);
        if (rally == null || rally.sabotage().active()) return;
        String playerTeam = Teams.resolvePlayerTeamId(player);
        if (!RallyRules.opposingTeams(playerTeam, rally.teamId())) return;

        long nowTick = server.overworld().getGameTime();
        if (rally.sabotage().remaining(nowTick) <= 0L) {
            detonateSabotage(server, data, rally);
            return;
        }
        rally.setSabotage(rally.sabotage().start(nowTick, player.getUUID()));
        data.markDirty();
        syncLoadedEntity(server, rally);
        int seconds = secondsLeft(rally.sabotage().endsAtTick(), nowTick);
        player.displayClientMessage(Component.literal("Уничтожение Rally Point: " + seconds + " с.")
                .withStyle(ChatFormatting.RED), true);
        broadcastToTeam(server, rally.teamId(),
                "Враг начал уничтожение Rally Point. Осталось " + seconds + " с.");
    }

    /** Любой союзник останавливает подрыв; следующий враг продолжит с того же места. */
    public static void handleSabotageStop(ServerPlayer player, UUID rallyId) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || rallyId == null) return;
        RallySavedData data = RallySavedData.get(server);
        Rally rally = data.byId(rallyId);
        if (rally == null || !rally.sabotage().active()
                || !RallyRules.alliedTeams(Teams.resolvePlayerTeamId(player), rally.teamId())) return;

        long nowTick = server.overworld().getGameTime();
        if (rally.sabotage().expired(nowTick)) {
            detonateSabotage(server, data, rally);
            return;
        }
        rally.setSabotage(rally.sabotage().pause(nowTick));
        data.markDirty();
        syncLoadedEntity(server, rally);
        int seconds = (int) Math.ceil(rally.sabotage().remainingTicks() / 20.0D);
        player.displayClientMessage(Component.literal("Уничтожение остановлено. Осталось " + seconds + " с.")
                .withStyle(ChatFormatting.GREEN), true);
        broadcastToTeam(server, rally.teamId(),
                "Уничтожение Rally Point остановлено. Осталось " + seconds + " с.");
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
        refillAmmo(player, level, entity.blockPosition());
    }

    /** Refill interaction for an independent pallet entity that is not a spawn point. */
    public static void handleStandaloneAmmoPalletInteract(ServerPlayer player, RallyEntity pallet) {
        if (player == null || pallet == null || !pallet.isStandaloneAmmoPallet()) return;
        refillAmmo(player, player.serverLevel(), pallet.blockPosition());
    }

    private static void refillAmmo(ServerPlayer player, ServerLevel level, BlockPos soundPosition) {
        int replenished = KitManager.refillAmmo(player);
        if (replenished <= 0) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.full_or_no_space")
                    .withStyle(net.minecraft.ChatFormatting.YELLOW), true);
            return;
        }
        player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.replenished",
                replenished, 999).withStyle(net.minecraft.ChatFormatting.GREEN), true);
        level.playSound(null, soundPosition, net.minecraft.sounds.SoundEvents.BUNDLE_INSERT,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 1.05F);
    }

    /** Проверяет каждый куб модели ралли индивидуально — с небольшим зазором, чтобы
     *  не блокировать места, где модель лишь касается края блока. */
    private static boolean hasPlacementSpace(ServerLevel level, Vec3 position, float yaw) {
        return RallyHitboxes.rallyFits(level, position, yaw);
    }

    private static AABB placementBounds(Vec3 position, float yaw) {
        return RallyHitboxes.modelBounds(position, yaw);
    }

    /** Переводит центр желаемого места в origin модели с учётом её асимметрии. */
    private static Vec3 placementOriginForModelCenter(Vec3 modelCenter, float yaw) {
        AABB localBounds = placementBounds(Vec3.ZERO, yaw);
        Vec3 localCenter = localBounds.getCenter();
        return new Vec3(modelCenter.x - localCenter.x,
                modelCenter.y - RallyHitboxes.RALLY_RENDER_OFFSET_Y,
                modelCenter.z - localCenter.z);
    }

    private static Vec3 blockCenterAt(Vec3 position) {
        return new Vec3(Math.floor(position.x) + 0.5D, position.y,
                Math.floor(position.z) + 0.5D);
    }

    /** A rally is placed independently; ammo pallets are a separate radial action. */
    @Nullable
    private static PlannedPlacement planPlacement(ServerLevel level, Vec3 rallyPosition, float yaw) {
        if (!hasPlacementSpace(level, rallyPosition, yaw)) return null;
        return new PlannedPlacement(rallyPosition, yaw);
    }

    /** Принимает игрока в пределах 0.2 блока от показанной сервером точки. */
    @Nullable
    private static PlannedPlacement hintedPlacement(ServerPlayer player, ServerLevel level, long nowTick) {
        PlacementHint hint = PLACEMENT_HINTS.get(player.getUUID());
        if (hint == null) return null;
        if (hint.expiresAtTick <= nowTick || !hint.dimension.equals(level.dimension().location().toString())) {
            PLACEMENT_HINTS.remove(player.getUUID());
            return null;
        }
        Vec3 current = player.position();
        double dx = current.x - hint.placement.rallyPosition.x;
        double dz = current.z - hint.placement.rallyPosition.z;
        if (dx * dx + dz * dz > PLACEMENT_HINT_TOLERANCE * PLACEMENT_HINT_TOLERANCE
                || Math.abs(current.y - rallyFloorY(hint.placement.rallyPosition)) > 0.55D) return null;
        // Перепроверка исключает установку в блок, который появился после подсказки.
        return planPlacement(level, hint.placement.rallyPosition, hint.placement.yaw);
    }

    /** Ближайшая свободная площадка: сначала на уровне игрока, потом на 1 блок выше. */
    @Nullable
    private static PlannedPlacement nearestPlacement(ServerLevel level, Vec3 playerPosition, float yaw) {
        Vec3 gridCenter = blockCenterAt(playerPosition);
        for (int dy : new int[] {0, 1}) {
            // Полублочная сетка всё ещё находит позиции вне центра блока, но не
            // превращает один клик в тысячи проверок 3D-моделей.
            // блока. Поэтому обычная постановка остаётся ровной, а подсказка может
            // показать точную свободную точку, не привязанную к середине блока.
            // Идём от ближайшего кольца к дальнему: после найденного места не нужно
            // просчитывать тысячи комбинаций из модели ралли и 139 кубов поддона.
            for (int radius = 0; radius <= 10; radius++) {
                PlannedPlacement bestOnRing = null;
                double bestDistanceSqr = Double.POSITIVE_INFINITY;
                for (int dxStep = -radius; dxStep <= radius; dxStep++) {
                    for (int dzStep = -radius; dzStep <= radius; dzStep++) {
                        if (Math.max(Math.abs(dxStep), Math.abs(dzStep)) != radius) continue;
                    double dx = dxStep * 0.5D;
                    double dz = dzStep * 0.5D;
                    double distanceSqr = dx * dx + dz * dz;
                    if (distanceSqr > 25.0D) continue;
                    Vec3 modelCenter = gridCenter.add(dx, dy, dz);
                    BlockPos support = BlockPos.containing(modelCenter.x, modelCenter.y - 0.01D, modelCenter.z);
                    // Опора — дешёвый отсев. Нельзя запускать OBB-планирование на воздухе.
                    if (!level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) continue;
                    Vec3 candidate = placementOriginForModelCenter(modelCenter, yaw);
                    PlannedPlacement planned = planPlacement(level, candidate, yaw);
                    if (planned != null && distanceSqr < bestDistanceSqr) {
                        bestOnRing = planned;
                        bestDistanceSqr = distanceSqr;
                    }
                }
            }
                if (bestOnRing != null) return bestOnRing;
            }
        }
        return null;
    }

    /** Клиентский круг показывает место, в котором должна стоять модель ралли. */
    private static void showPlacementHint(ServerPlayer player, ServerLevel level,
                                          PlannedPlacement placement, long nowTick) {
        // Это не контур модели, а точная метка позиции ног игрока: Ø 0.5 блока.
        PLACEMENT_HINTS.put(player.getUUID(), new PlacementHint(placement,
                level.dimension().location().toString(), nowTick + PLACEMENT_HINT_LIFETIME_TICKS));
        PjmNetworking.sendToPlayer(player, new RallyPlacementHintPacket(
                placement.rallyPosition.x, rallyFloorY(placement.rallyPosition), placement.rallyPosition.z, 0.25F,
                (int) PLACEMENT_HINT_LIFETIME_TICKS));
        player.displayClientMessage(Component.literal("Встань в отмеченную область")
                .withStyle(ChatFormatting.GREEN), true);
    }

    /** Converts the visual centre selected by the search into the independent pallet origin. */
    private static Vec3 ammoPalletOriginForModelCenter(Vec3 modelCenter, float yaw) {
        AABB localBounds = RallyHitboxes.ammoPalletBounds(Vec3.ZERO, yaw);
        Vec3 localCenter = localBounds.getCenter();
        return new Vec3(modelCenter.x - localCenter.x,
                modelCenter.y - localBounds.minY,
                modelCenter.z - localCenter.z);
    }

    @Nullable
    private static Vec3 hintedAmmoPalletPlacement(ServerPlayer player, ServerLevel level, long nowTick) {
        AmmoPalletPlacementHint hint = AMMO_PALLET_HINTS.get(player.getUUID());
        if (hint == null) return null;
        if (hint.expiresAtTick <= nowTick || !hint.dimension.equals(level.dimension().location().toString())) {
            AMMO_PALLET_HINTS.remove(player.getUUID());
            return null;
        }
        Vec3 current = player.position();
        double dx = current.x - hint.position.x;
        double dz = current.z - hint.position.z;
        if (dx * dx + dz * dz > PLACEMENT_HINT_TOLERANCE * PLACEMENT_HINT_TOLERANCE
                || Math.abs(current.y - hint.floorY) > 0.55D) return null;
        return RallyHitboxes.ammoPalletFits(level, hint.position, hint.yaw) ? hint.position : null;
    }

    /** Same 5-block, level-first search policy as rally placement, but only against pallet OBBs. */
    @Nullable
    private static Vec3 nearestAmmoPalletPlacement(ServerLevel level, Vec3 playerPosition, float yaw) {
        Vec3 gridCenter = blockCenterAt(playerPosition);
        for (int dy : new int[] {0, 1}) {
            for (int radius = 0; radius <= 10; radius++) {
                Vec3 bestOnRing = null;
                double bestDistanceSqr = Double.POSITIVE_INFINITY;
                for (int dxStep = -radius; dxStep <= radius; dxStep++) {
                    for (int dzStep = -radius; dzStep <= radius; dzStep++) {
                        if (Math.max(Math.abs(dxStep), Math.abs(dzStep)) != radius) continue;
                        double dx = dxStep * 0.5D;
                        double dz = dzStep * 0.5D;
                        if (dx * dx + dz * dz > 25.0D) continue;
                        Vec3 modelCenter = gridCenter.add(dx, dy, dz);
                        BlockPos support = BlockPos.containing(modelCenter.x, modelCenter.y - 0.01D, modelCenter.z);
                        if (!level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) continue;
                        Vec3 candidate = ammoPalletOriginForModelCenter(modelCenter, yaw);
                        if (!RallyHitboxes.ammoPalletFits(level, candidate, yaw)) continue;
                        double distanceSqr = dx * dx + dz * dz;
                        if (distanceSqr < bestDistanceSqr) {
                            bestDistanceSqr = distanceSqr;
                            bestOnRing = candidate;
                        }
                    }
                }
                if (bestOnRing != null) return bestOnRing;
            }
        }
        return null;
    }

    private static void showAmmoPalletHint(ServerPlayer player, ServerLevel level, Vec3 origin,
                                            float yaw, long nowTick) {
        double floorY = RallyHitboxes.ammoPalletBounds(origin, yaw).minY;
        AMMO_PALLET_HINTS.put(player.getUUID(), new AmmoPalletPlacementHint(origin, yaw, floorY,
                level.dimension().location().toString(), nowTick + PLACEMENT_HINT_LIFETIME_TICKS));
        PjmNetworking.sendToPlayer(player, new RallyPlacementHintPacket(
                origin.x, floorY, origin.z, 0.25F, (int) PLACEMENT_HINT_LIFETIME_TICKS));
        player.displayClientMessage(Component.literal("Встань в отмеченную область")
                .withStyle(ChatFormatting.GREEN), true);
    }

    /** Legacy helper for existing combined rally+pallet entities saved before the split. */
    @Nullable
    private static Vec3 nearestAmmoPalletOffset(ServerLevel level, Vec3 rallyOrigin, float yaw) {
        // Поддон не обязан стоять в центре соседнего блока. Идём кольцами от ралли,
        // чтобы после первого свободного кольца не тратить серверный тик на тысячи
        // дальних OBB-проверок.
        final double step = 0.25D;
        final int radiusSteps = 20; // 5 блоков от ралли
        // Origin ралли — его игровая и видимая плоскость пола. Наклонная
        // декоративная деталь GeoJSON может выступать ниже, но не задаёт высоту
        // постановки ни ралли, ни поддона.
        double rallyFloor = rallyFloorY(rallyOrigin);
        double palletLocalFloor = RallyHitboxes.ammoPalletBounds(Vec3.ZERO, yaw).minY;
        double palletBaseY = rallyFloor - palletLocalFloor;
        AABB rallyBounds = RallyHitboxes.modelBounds(rallyOrigin, yaw);
        for (int radius = 1; radius <= radiusSteps; radius++) {
            Vec3 bestOnRing = null;
            double bestDistanceSqr = Double.POSITIVE_INFINITY;
            for (int dxStep = -radius; dxStep <= radius; dxStep++) {
                for (int dzStep = -radius; dzStep <= radius; dzStep++) {
                    if (Math.max(Math.abs(dxStep), Math.abs(dzStep)) != radius) continue;
                double x = rallyOrigin.x + dxStep * step;
                double z = rallyOrigin.z + dzStep * step;
                for (int dy : new int[] {0, 1}) {
                    double y = palletBaseY + dy;
                    BlockPos support = BlockPos.containing(x, y - 0.01D, z);
                    if (!level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) continue;
                    Vec3 palletOrigin = new Vec3(x, y, z);
                    // Сначала дешёвая envelope-проверка между двумя обязательными
                    // объектами. Для расстановки безопасный зазор лучше, чем попытка
                    // поставить модели вплотную с десятками тысяч SAT-проверок.
                    if (!rallyBounds.intersects(RallyHitboxes.ammoPalletBounds(palletOrigin, yaw))
                            && RallyHitboxes.ammoPalletFits(level, palletOrigin, yaw)) {
                        Vec3 offset = new Vec3(x - rallyOrigin.x, y - rallyOrigin.y, z - rallyOrigin.z);
                        double distanceSqr = offset.lengthSqr();
                        if (distanceSqr < bestDistanceSqr) {
                            bestDistanceSqr = distanceSqr;
                            bestOnRing = offset;
                        }
                    }
                }
            }
            }
            if (bestOnRing != null) return bestOnRing;
        }
        return null;
    }

    /** Высота пола модели после общего сдвига рендера и OBB. */
    private static double rallyFloorY(Vec3 rallyOrigin) {
        return rallyOrigin.y + RallyHitboxes.RALLY_RENDER_OFFSET_Y;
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
        ServerPlayer attacker = source.getEntity() instanceof ServerPlayer player ? player : null;
        finishDestroyed(server, data, rally, attacker);
    }

    private static void finishDestroyed(MinecraftServer server, RallySavedData data, Rally rally,
                                        @Nullable ServerPlayer attacker) {
        if (rally.ownerId() != null) {
            data.startDestroyedCooldown(rally.ownerId(),
                    server.overworld().getGameTime() + DESTROYED_COOLDOWN_TICKS);
        }
        if (attacker != null) {
            ru.liko.pjmbasemod.common.rank.RankService.addXp(attacker, DESTROY_RALLY_XP, "rally_destroy");
        }
        removeRally(server, data, rally);
        broadcastToTeam(server, rally.teamId(), "Точка сбора уничтожена противником.");
    }

    /** Финал таймера: летально до 3 блоков, кубическое затухание до 8, без урона блокам. */
    private static void detonateSabotage(MinecraftServer server, RallySavedData data, Rally rally) {
        ServerLevel level = levelOf(server, rally);
        ServerPlayer attacker = rally.sabotage().attackerId() == null ? null
                : server.getPlayerList().getPlayer(rally.sabotage().attackerId());
        if (level != null) {
            level.getChunkAt(rally.pos());
            RallyEntity entity = level.getEntity(rally.id()) instanceof RallyEntity loaded ? loaded : null;
            Vec3 center = rally.position().add(0.0D, 0.75D, 0.0D);
            Explosions.at(level, center)
                    .blast(BlastSpec.lethal(3.0D, 8.0D, 18.0F, Falloff.CUBIC))
                    .source(entity)
                    .attributedTo(attacker)
                    .knockback(0.015D)
                    .vfx(Particles.EXPLOSION_SMALL)
                    .detonate();
            level.playSound(null, center.x, center.y, center.z,
                    SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 1.0F, 1.05F);
        }
        finishDestroyed(server, data, rally, attacker);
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

    private static void syncLoadedEntity(MinecraftServer server, Rally rally) {
        ServerLevel level = levelOf(server, rally);
        if (level != null && level.getEntity(rally.id()) instanceof RallyEntity entity) {
            entity.syncFromRally(rally);
        }
    }

    /** Подрыв проверяется каждый тик; остальное обслуживание ралли остаётся секундным. */
    public static void onServerTick(MinecraftServer server) {
        if (server == null || !Config.isRallyEnabled()) return;
        RallySavedData data = RallySavedData.get(server);
        long nowTick = server.overworld().getGameTime();
        for (Rally rally : java.util.List.copyOf(data.all())) {
            if (rally.sabotage().expired(nowTick)) detonateSabotage(server, data, rally);
        }
        if (++tickCounter % 20 != 0) return;
        armExpiredRelocationCooldowns(data, nowTick);
        data.prunePlacementCooldowns(nowTick);
        PLACEMENT_HINTS.entrySet().removeIf(entry -> entry.getValue().expiresAtTick <= nowTick);
        AMMO_PALLET_HINTS.entrySet().removeIf(entry -> entry.getValue().expiresAtTick <= nowTick);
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
        return Config.isRallyEnabled() && RallyRules.available(cooldownSeconds(server, rally),
                enemyNearby(server, rally), rally.sabotage().active());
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
        PLACEMENT_HINTS.clear();
        AMMO_PALLET_HINTS.clear();
    }

    /**
     * Владелец отряда и его выбранная роль — разные состояния. Размещение боевых
     * объектов разрешено лишь когда совпадают оба: иначе бывший командир мог бы
     * поставить их, временно оставшись владельцем отряда в другой роли.
     */
    private static boolean isSquadCommander(ServerPlayer player) {
        return SquadManager.isSquadLeader(player)
                && RoleService.currentRole(player) == CombatRole.SQUAD_LEADER;
    }

    private record PlannedPlacement(Vec3 rallyPosition, float yaw) {}
    private record PlacementHint(PlannedPlacement placement, String dimension, long expiresAtTick) {}
    private record AmmoPalletPlacementHint(Vec3 position, float yaw, double floorY,
                                           String dimension, long expiresAtTick) {}
}
