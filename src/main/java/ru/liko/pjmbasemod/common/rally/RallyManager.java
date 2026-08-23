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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmapi.api.explosion.BlastSpec;
import ru.liko.pjmapi.api.explosion.Explosions;
import ru.liko.pjmapi.api.fx.Particles;
import ru.liko.pjmapi.api.math.Falloff;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.construction.ConstructionCandidate;
import ru.liko.pjmbasemod.common.construction.ConstructionOwnershipRules;
import ru.liko.pjmbasemod.common.construction.ConstructionPlacementEvaluator;
import ru.liko.pjmbasemod.common.construction.ConstructionPlacementGeometry;
import ru.liko.pjmbasemod.common.construction.ConstructionRules;
import ru.liko.pjmbasemod.common.construction.ConstructionZoneService;
import ru.liko.pjmbasemod.common.construction.PlacementFailure;
import ru.liko.pjmbasemod.common.construction.PlacementKind;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.init.PjmSounds;
import ru.liko.pjmbasemod.common.kit.KitManager;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.squad.Squad;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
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
                secondsLeft(data.placementCooldownUntil(player.getUUID()), nowTick),
                Config.getRallyBuildZoneRadius()));
    }

    /** Серверно-авторитетное подтверждение кандидата общего placement-режима. */
    public static PlacementFailure handleConstructionPlace(ServerPlayer player,
                                                           ConstructionCandidate requested) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || requested == null || requested.kind() == null
                || requested.origin() == null || !Float.isFinite(requested.yaw())) {
            return PlacementFailure.SERVER_REJECTED;
        }
        ConstructionCandidate candidate = requested.normalized();
        PlacementKind kind = candidate.kind();
        Vec3 position = candidate.origin();
        if (!Config.isRallyEnabled()) return PlacementFailure.DISABLED;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) return PlacementFailure.NO_PERMISSION;

        Squad squad = SquadManager.squadOf(player);
        if (squad == null || !isSquadCommander(player)) return PlacementFailure.NO_PERMISSION;
        if (!player.onGround() || player.isPassenger() || player.isInWater()) {
            return PlacementFailure.NOT_ON_GROUND;
        }

        ServerLevel level = player.serverLevel();
        float yaw = candidate.yaw();
        Vec3 eye = player.getEyePosition();
        Vec3 rayEnd = eye.add(player.getViewVector(1.0F)
                .scale(ConstructionRules.MAX_PLACEMENT_DISTANCE));
        BlockHitResult aimedSurface = level.clip(new ClipContext(eye, rayEnd,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (aimedSurface.getType() != HitResult.Type.BLOCK
                || aimedSurface.getDirection() != Direction.UP) {
            return PlacementFailure.NO_SURFACE;
        }
        Vec3 authoritativePosition = ConstructionPlacementGeometry.originForSurface(
                kind, aimedSurface.getLocation(), yaw);
        if (authoritativePosition.distanceToSqr(position) > 0.04D) {
            return PlacementFailure.NO_LINE_OF_SIGHT;
        }
        position = authoritativePosition;
        Vec3 surfaceCenter = ConstructionPlacementGeometry.surfaceCenter(kind, position, yaw);
        Vec3 reach = surfaceCenter.subtract(eye);
        if (!ConstructionRules.withinPlacementReach(reach.x, reach.y, reach.z)) {
            return PlacementFailure.TOO_FAR;
        }
        PlacementFailure worldFailure = ConstructionPlacementEvaluator.evaluateWorld(
                level, kind, position, yaw, player);
        if (worldFailure != PlacementFailure.NONE) return worldFailure;

        long nowTick = server.overworld().getGameTime();
        RallySavedData data = RallySavedData.get(server);
        if (kind == PlacementKind.AMMO_PALLET) {
            Rally anchor = data.ofSquad(team, squad.id());
            if (anchor == null) return PlacementFailure.NO_RALLY;
            if (!ConstructionRules.withinBuildZone(level.dimension().location().toString(), squad.id(),
                    surfaceCenter.x, surfaceCenter.z, anchor.dimension(), anchor.squadId(),
                    anchor.position().x, anchor.position().z, Config.getRallyBuildZoneRadius())) {
                return PlacementFailure.OUTSIDE_BUILD_ZONE;
            }
            RallyEntity pallet = PjmEntities.RALLY.get().create(level);
            if (pallet == null) return PlacementFailure.SERVER_REJECTED;
            pallet.moveTo(position.x, position.y, position.z, yaw, 0F);
            pallet.yRotO = yaw;
            pallet.attachToRally(anchor, player.getUUID());
            if (!level.addFreshEntity(pallet)) return PlacementFailure.SERVER_REJECTED;
            level.playSound(null, position.x, position.y, position.z,
                    PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 0.8F, 1.1F);
            return PlacementFailure.NONE;
        }

        armExpiredRelocationCooldowns(data, nowTick);
        if (!data.canPlace(player.getUUID(), nowTick)) {
            return PlacementFailure.COOLDOWN;
        }

        // Одна точка на отряд. Переставить её можно только автору и только в первые две минуты.
        Rally previous = data.ofSquad(team, squad.id());
        if (previous != null) {
            if (previous.ownerId() != null && !previous.ownerId().equals(player.getUUID())) {
                return PlacementFailure.NO_PERMISSION;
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
        if (entity == null) return PlacementFailure.SERVER_REJECTED;

        entity.moveTo(position.x, position.y, position.z, yaw, 0F);
        entity.yRotO = yaw;
        entity.markBoxFloorAligned();
        entity.setOwnerId(player.getUUID());
        Rally placed = new Rally(entity.getUUID(), team, squad.id(),
                level.dimension().location().toString(), position, player.getUUID(),
                nowTick + RELOCATE_WINDOW_TICKS);
        data.put(placed);
        entity.syncFromRally(placed);
        if (!level.addFreshEntity(entity)) {
            data.remove(placed.id());
            return PlacementFailure.SERVER_REJECTED;
        }
        // Старая точка остаётся, пока новая не была записана и добавлена в мир. После
        // успешной новой постановки она удаляется автоматически.
        if (previous != null) removeRally(server, data, previous);
        ConstructionZoneService.broadcast(server);
        level.playSound(null, position.x, position.y, position.z,
                PjmSounds.RALLY_PLACE.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
        return PlacementFailure.NONE;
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

    /** Shift + Interaction: автор убирает своё, действующий Squad Leader — объект своего отряда. */
    public static void handleDismantle(ServerPlayer player, RallyEntity construction) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || construction == null || construction.isRemoved()
                || construction.level() != player.serverLevel() || !player.isShiftKeyDown()) {
            return;
        }

        RallySavedData data = RallySavedData.get(server);
        Rally parent;
        UUID ownerId;
        if (construction.isStandaloneAmmoPallet()) {
            parent = construction.anchorRallyId().map(data::byId).orElse(null);
            ownerId = construction.ownerId().orElse(null);
        } else {
            parent = data.byId(construction.getUUID());
            ownerId = parent == null ? null : parent.ownerId();
        }
        if (parent == null) {
            if (construction.isStandaloneAmmoPallet()) construction.discard();
            return;
        }

        Squad playerSquad = SquadManager.squadOf(player);
        int playerSquadId = playerSquad == null ? -1 : playerSquad.id();
        boolean allowed = ConstructionOwnershipRules.canDismantle(
                player.getUUID(), isSquadCommander(player), Teams.resolvePlayerTeamId(player),
                playerSquadId, ownerId, parent.teamId(), parent.squadId());
        if (!allowed) {
            deny(player, "Демонтировать постройку может её автор или командир этого отделения.");
            return;
        }

        if (construction.isStandaloneAmmoPallet()) {
            construction.discard();
            player.displayClientMessage(Component.literal("Постройка демонтирована.")
                    .withStyle(ChatFormatting.GREEN), true);
        } else {
            removeRally(server, data, parent);
            player.displayClientMessage(Component.literal("Точка сбора демонтирована.")
                    .withStyle(ChatFormatting.GREEN), true);
        }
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
        removeOwnedConstructions(server, rally);
        ServerLevel level = levelOf(server, rally);
        if (level != null && level.getEntity(rally.id()) instanceof RallyEntity entity) entity.discard();
        data.remove(rally.id());
        ConstructionZoneService.broadcast(server);
    }

    /** Удаляет загруженные дочерние постройки; выгруженные удалятся своим tick-guard при загрузке. */
    private static void removeOwnedConstructions(MinecraftServer server, Rally rally) {
        List<RallyEntity> owned = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity candidate : level.getAllEntities()) {
                if (candidate instanceof RallyEntity construction
                        && construction.isStandaloneAmmoPallet()
                        && (construction.belongsTo(rally.id())
                            || legacyConstructionBelongsTo(construction, level, rally))) {
                    owned.add(construction);
                }
            }
        }
        owned.forEach(Entity::discard);
    }

    private static boolean legacyConstructionBelongsTo(RallyEntity construction,
                                                        ServerLevel level, Rally rally) {
        if (construction.anchorRallyId().isPresent()) return false;
        ConstructionOwnershipRules.AnchorCandidate candidate =
                new ConstructionOwnershipRules.AnchorCandidate(
                        rally.id(), rally.ownerId(), rally.dimension(),
                        rally.position().x, rally.position().z);
        return ConstructionOwnershipRules.findLegacyAnchor(
                List.of(candidate), construction.ownerId().orElse(null),
                level.dimension().location().toString(), construction.getX(), construction.getZ(),
                Config.getRallyBuildZoneRadius()) != null;
    }

    /** Секундная проверка родителя отдельной постройки и миграция старых поддонов. */
    public static void maintainStandaloneConstruction(RallyEntity construction) {
        if (construction == null || !construction.isStandaloneAmmoPallet()
                || construction.level().isClientSide() || construction.level().getServer() == null) {
            return;
        }
        MinecraftServer server = construction.level().getServer();
        RallySavedData data = RallySavedData.get(server);
        UUID anchorId = construction.anchorRallyId().orElse(null);
        Rally anchor = anchorId == null ? findLegacyAnchor(data, construction) : data.byId(anchorId);
        if (anchor == null) {
            construction.discard();
            return;
        }
        construction.attachToRally(anchor, construction.ownerId().orElse(null));
    }

    @Nullable
    private static Rally findLegacyAnchor(RallySavedData data, RallyEntity construction) {
        List<ConstructionOwnershipRules.AnchorCandidate> candidates = data.all().stream()
                .map(rally -> new ConstructionOwnershipRules.AnchorCandidate(
                        rally.id(), rally.ownerId(), rally.dimension(),
                        rally.position().x, rally.position().z))
                .toList();
        ConstructionOwnershipRules.AnchorCandidate selected = ConstructionOwnershipRules.findLegacyAnchor(
                candidates, construction.ownerId().orElse(null),
                construction.level().dimension().location().toString(),
                construction.getX(), construction.getZ(), Config.getRallyBuildZoneRadius());
        return selected == null ? null : data.byId(selected.id());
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
        ConstructionZoneService.broadcast(server);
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

}
