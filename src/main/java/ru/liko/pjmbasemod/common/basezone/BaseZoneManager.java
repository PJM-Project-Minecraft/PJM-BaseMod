package ru.liko.pjmbasemod.common.basezone;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.teams.Teams;

import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.BaseZoneMapSyncPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Серверный enforcement зон базы: предупреждение врагу, отсчёт и смерть. */
public final class BaseZoneManager {

    /** Кастомный источник урона (см. data/pjmbasemod/damage_type/base_zone.json). */
    public static final ResourceKey<DamageType> BASE_ZONE_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "base_zone"));

    /** Оставшиеся тики отсчёта до смерти по игрокам (рантайм, не персистится). */
    private static final Map<UUID, Integer> COUNTDOWN = new HashMap<>();

    private BaseZoneManager() {}

    public static void onPlayerTick(ServerPlayer player) {
        if (!Config.isBaseZoneEnabled()) { clear(player); return; }

        // OP-приоритет + админ-осмотр: creative/spectator игнорируют защиту.
        if (player.hasPermissions(2) || player.isCreative() || player.isSpectator()) {
            clear(player);
            return;
        }

        MinecraftServer server = player.getServer();
        if (server == null) return;
        ServerLevel level = player.serverLevel();
        String dimension = level.dimension().location().toString();

        BaseZone zone = BaseZoneSavedData.get(server).findZoneAt(dimension, player.blockPosition());
        if (zone == null) { clear(player); return; }

        String team = Teams.resolvePlayerTeamId(player);
        // Свой ходит по своей базе — отсчёта и смерти нет.
        if (!zone.owner().isBlank() && zone.owner().equals(team)) { clear(player); return; }

        // Игрок-враг внутри чужой зоны — ведём отсчёт.
        UUID id = player.getUUID();
        Integer prev = COUNTDOWN.get(id);
        int remaining = (prev == null) ? Config.getBaseZoneCountdownSeconds() * 20 : prev - 1;

        if (remaining <= 0) {
            COUNTDOWN.remove(id);
            kill(player, level, zone.owner());
            return;
        }

        COUNTDOWN.put(id, remaining);
        if (prev == null || remaining % 20 == 0) {
            int secondsLeft = (remaining + 19) / 20; // ceil до целых секунд
            sendWarning(player, secondsLeft);
        }
    }

    public static void onPlayerLogout(ServerPlayer player) {
        COUNTDOWN.remove(player.getUUID());
    }

    /**
     * Находится ли игрок внутри зоны базы своей фракции.
     *
     * <p>Проверка вхождения нужна не только защите зоны: на ней держится гейт меню кита.
     * Спектейтор и creative считаются внутри, если координаты внутри — экран им не запрещаем.</p>
     */
    public static boolean isInsideOwnZone(ServerPlayer player) {
        if (player == null) return false;
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        String dimension = player.serverLevel().dimension().location().toString();
        BaseZone zone = BaseZoneSavedData.get(server).findZoneAt(dimension, player.blockPosition());
        if (zone == null) return false;
        String team = Teams.resolvePlayerTeamId(player);
        return !zone.owner().isBlank() && zone.owner().equals(team);
    }

    /** Позиция возрождения на базе: измерение и точные координаты. */
    public record SpawnPos(ServerLevel level, double x, double y, double z) {}

    /**
     * Точка возрождения фракции — ближайшая к центру безопасная колонка завершённой зоны базы.
     * {@code null}, если у фракции нет завершённой зоны: тогда возрождение остаётся ванильным.
     *
     * <p>Раньше этот расчёт жил приватным в {@code MatchManager} и обслуживал только фазу
     * STAGING. Потребителей теперь два — телепорт живого и респавн мёртвого, — поэтому метод
     * возвращает позицию, а не двигает игрока.</p>
     */
    @Nullable
    public static SpawnPos spawnPos(MinecraftServer server, String team) {
        if (server == null || team == null || team.isBlank()) return null;
        for (BaseZone zone : BaseZoneSavedData.get(server).zones()) {
            if (!zone.isComplete() || !zone.owner().equals(team)) continue;
            ServerLevel level = levelByName(server, zone.dimension());
            if (level == null) return null;
            BaseSpawnSearch.Column safe = BaseSpawnSearch.firstSafe(
                    BaseSpawnSearch.columns(zone.minX(), zone.maxX(), zone.minZ(), zone.maxZ()),
                    column -> isSafeSpawn(level, spawnFeet(level, zone, column))).orElse(null);
            if (safe != null) {
                BlockPos feet = spawnFeet(level, zone, safe);
                return new SpawnPos(level, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
            }
            Pjmbasemod.LOGGER.warn("BaseZone: в зоне {} фракции {} нет безопасной точки возрождения",
                    zone.name(), team);
            return null;
        }
        return null;
    }

    private static BlockPos spawnFeet(ServerLevel level, BaseZone zone, BaseSpawnSearch.Column column) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.x(), column.z());
        return new BlockPos(column.x(), Math.max(y, zone.minY()), column.z());
    }

    /** Два свободных блока, сухая позиция и полноценная безопасная опора под ногами. */
    private static boolean isSafeSpawn(ServerLevel level, BlockPos feet) {
        if (feet.getY() <= level.getMinBuildHeight()
                || feet.getY() + 1 >= level.getMaxBuildHeight()) return false;
        BlockPos head = feet.above();
        BlockPos below = feet.below();
        BlockState floor = level.getBlockState(below);
        if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                || !level.getBlockState(head).getCollisionShape(level, head).isEmpty()) return false;
        if (!level.getFluidState(feet).isEmpty() || !level.getFluidState(head).isEmpty()) return false;
        if (!floor.isFaceSturdy(level, below, Direction.UP) || !floor.getFluidState().isEmpty()) return false;
        return !floor.is(Blocks.MAGMA_BLOCK)
                && !floor.is(Blocks.CACTUS)
                && !floor.is(Blocks.CAMPFIRE)
                && !floor.is(Blocks.SOUL_CAMPFIRE)
                && !floor.is(Blocks.POWDER_SNOW);
    }

    /** Телепорт в центр своей базы. {@code false} — у фракции нет зоны, игрока не трогали. */
    public static boolean teleportToOwnBase(MinecraftServer server, ServerPlayer player) {
        String team = Teams.resolvePlayerTeamId(player);
        SpawnPos pos = spawnPos(server, team);
        if (pos == null) return false;
        player.teleportTo(pos.level(), pos.x(), pos.y(), pos.z(), player.getYRot(), player.getXRot());
        return true;
    }

    private static ServerLevel levelByName(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(dimension)) return level;
        }
        return null;
    }

    // --- Синхронизация зон на карту (S→C) ---

    private static int broadcastCheckCounter = 0;
    private static int lastBroadcastSig = 0;

    private static BaseZoneMapSyncPacket buildPacket(MinecraftServer server) {
        List<BaseZoneView> views = new ArrayList<>();
        for (BaseZone z : BaseZoneSavedData.get(server).zones()) {
            if (!z.isComplete()) continue;
            views.add(new BaseZoneView(z.name(), z.displayName(), z.dimension(), z.owner(),
                    Teams.color(server, z.owner()), z.minX(), z.minZ(), z.maxX(), z.maxZ()));
        }
        return new BaseZoneMapSyncPacket(views);
    }

    /** Первичная синхронизация зон конкретному игроку (логин). */
    public static void sendTo(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server != null) PjmNetworking.sendToPlayer(player, buildPacket(server));
    }

    /** Раз в секунду: если набор зон изменился — разослать всем. Зоны меняются редко (OP-команды). */
    public static void broadcastIfChanged(MinecraftServer server) {
        if (++broadcastCheckCounter < 20) return;
        broadcastCheckCounter = 0;
        BaseZoneMapSyncPacket packet = buildPacket(server);
        int sig = packet.zones().hashCode();
        if (sig == lastBroadcastSig) return;
        lastBroadcastSig = sig;
        PjmNetworking.sendToAll(server, packet);
    }

    /**
     * Неуязвимость защитников внутри своей зоны базы: игрок, стоящий в зоне, чей {@code owner}
     * совпадает с его scoreboard-командой, не получает урон **ни от одного игрока** — ни от
     * союзника (тимкилл), ни от врага (обстрел базы снаружи).
     *
     * <p>Отменяется только урон, инициированный игроком. Мобы, падение, окружение и отсчёт
     * {@link #BASE_ZONE_DAMAGE} действуют как обычно. Урон самому себе (в т.ч. от своей
     * взрывчатки) тоже не отменяется. Урон, который наносит сам защитник, не затрагивается —
     * стрелять из зоны наружу можно.</p>
     *
     * @param attacker сущность-инициатор урона ({@code DamageSource.getEntity()} — для снарядов это стрелок)
     * @param victim   пострадавший игрок
     * @return {@code true}, если урон нужно отменить
     */
    public static boolean shouldCancelPlayerDamage(Entity attacker, ServerPlayer victim) {
        if (!Config.isBaseZoneEnabled()) return false;
        if (!(attacker instanceof ServerPlayer) || attacker == victim) return false;

        String victimTeam = Teams.resolvePlayerTeamId(victim);
        if (victimTeam == null || victimTeam.isBlank()) return false;

        MinecraftServer server = victim.getServer();
        if (server == null) return false;
        String dimension = victim.serverLevel().dimension().location().toString();
        BaseZone zone = BaseZoneSavedData.get(server).findZoneAt(dimension, victim.blockPosition());
        return zone != null && !zone.owner().isBlank() && zone.owner().equals(victimTeam);
    }

    /**
     * Отключение урона от взрывов (SBW) и гранат (WarBorn) внутри любой зоны базы. Защищает
     * защитников базы от закидывания взрывчаткой. Ловит:
     * <ul>
     *   <li>любой тип урона с тегом {@link DamageTypeTags#IS_EXPLOSION} — ванильный взрыв гранаты
     *       WarBorn ({@code minecraft:explosion}/{@code player_explosion}) и большинство взрывов SBW
     *       ({@code projectile_explosion}, {@code custom_explosion}, {@code lunge_mine});</li>
     *   <li>SBW-типы взрыва вне тега — {@code superbwarfare:vehicle_explosion}, {@code superbwarfare:mine};</li>
     *   <li>любой урон от сущности из мода {@code warbornexplosives} — осколки ({@code ShrapnelEntity},
     *       тип {@code minecraft:thrown}) и сама граната.</li>
     * </ul>
     *
     * @param source источник урона
     * @param victim пострадавший игрок
     * @return {@code true}, если урон нужно отменить
     */
    public static boolean shouldCancelExplosion(DamageSource source, ServerPlayer victim) {
        if (!Config.isBaseZoneEnabled() || !Config.isBaseZoneBlockExplosions()) return false;
        if (!isExplosiveSource(source)) return false;

        MinecraftServer server = victim.getServer();
        if (server == null) return false;
        String dimension = victim.serverLevel().dimension().location().toString();
        return BaseZoneSavedData.get(server).findZoneAt(dimension, victim.blockPosition()) != null;
    }

    /**
     * Иммунитет техники (SBW) внутри зоны базы — тот же принцип, что и для защитников:
     * отменяется урон, инициированный игроком, и урон от взрывов (если включён
     * {@code blockExplosions}). Столкновения, лава, падение и урон от мобов действуют как обычно.
     *
     * <p>Команда техники намеренно не проверяется (у {@code VehicleEntity} её нет, а
     * {@code lastDriver} может быть офлайн): защищена любая техника в любой зоне. Враг в чужой
     * зоне и так гибнет по отсчёту, поэтому техника у базы де-факто принадлежит владельцу зоны.</p>
     *
     * <p>Вызывается из {@code SbwVehicleImmunityMixin} (HEAD {@code VehicleEntity.hurt}):
     * SBW списывает здоровье в {@code onHurt} ещё до {@code super.hurt}, поэтому
     * {@code EntityInvulnerabilityCheckEvent} тут не работает.</p>
     */
    public static boolean shouldCancelVehicleDamage(Entity vehicle, DamageSource source) {
        if (!Config.isBaseZoneEnabled()) return false;

        boolean byPlayer = source.getEntity() instanceof ServerPlayer;
        boolean explosive = Config.isBaseZoneBlockExplosions() && isExplosiveSource(source);
        if (!byPlayer && !explosive) return false;

        MinecraftServer server = vehicle.getServer();
        if (server == null) return false;
        String dimension = vehicle.level().dimension().location().toString();
        return BaseZoneSavedData.get(server).findZoneAt(dimension, vehicle.blockPosition()) != null;
    }

    /**
     * Запрет развёртывания и метательной взрывчатки внутри зоны базы
     * (см. {@code baseZone.blockedItems}).
     *
     * <p>Зона делает защитников и технику неуязвимыми, поэтому миномёт, дрон или мина, поставленные
     * внутри, стреляют по карте из-под щита — команда зоны здесь не проверяется, запрет действует
     * и на владельцев. Исключение только для OP и creative/spectator, как и у остального
     * enforcement'а зоны.</p>
     *
     * <p>Проверяются <b>обе</b> позиции — игрока и целевого блока: иначе запрет обходится
     * постановкой с края зоны наружу или снаружи внутрь.</p>
     *
     * @param target позиция клика по блоку либо {@code null}, если предмет применён «в воздух»
     * @return {@code true}, если применение нужно отменить (игрок уже уведомлён)
     */
    public static boolean shouldCancelUse(ServerPlayer player, ItemStack stack, @Nullable BlockPos target) {
        if (!Config.isBaseZoneEnabled() || player == null || stack.isEmpty()) return false;
        if (player.hasPermissions(2) || player.isCreative() || player.isSpectator()) return false;
        if (!Config.isBaseZoneBlockedItem(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return false;

        MinecraftServer server = player.getServer();
        if (server == null) return false;
        String dimension = player.serverLevel().dimension().location().toString();
        BaseZoneSavedData zones = BaseZoneSavedData.get(server);
        boolean inZone = zones.findZoneAt(dimension, player.blockPosition()) != null
                || (target != null && zones.findZoneAt(dimension, target) != null);
        if (!inZone) return false;

        player.displayClientMessage(
                Component.translatable("gui.pjmbasemod.basezone.item_blocked").withStyle(ChatFormatting.RED), true);
        return true;
    }

    /**
     * Серверный гейт для стратегического удара: круг поражения в XZ не должен пересекать
     * ни одну завершённую базовую зону. Y намеренно игнорируется — цель выбирается на 2D-карте.
     */
    public static boolean intersectsProtectedStrikeArea(MinecraftServer server, String dimension,
                                                        double x, double z, double radius) {
        if (server == null || dimension == null) return false;
        double safeRadius = Math.max(0.0, radius);
        for (BaseZone zone : BaseZoneSavedData.get(server).zones()) {
            if (!zone.isComplete() || !zone.dimension().equals(dimension)) continue;
            if (ru.liko.pjmbasemod.common.missile.MissileTargetPolicy.circleIntersectsRectangle(
                    x, z, safeRadius, zone.minX(), zone.minZ(), zone.maxX(), zone.maxZ())) return true;
        }
        return false;
    }

    private static boolean isExplosiveSource(DamageSource source) {
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return true;

        ResourceLocation typeId = source.typeHolder().unwrapKey()
                .map(ResourceKey::location).orElse(null);
        if (typeId != null && "superbwarfare".equals(typeId.getNamespace())) {
            String path = typeId.getPath();
            if (path.contains("explosion") || path.contains("mine")) return true;
        }

        Entity direct = source.getDirectEntity();
        if (direct != null) {
            ResourceLocation entId = BuiltInRegistries.ENTITY_TYPE.getKey(direct.getType());
            if ("warbornexplosives".equals(entId.getNamespace())) return true;
        }
        return false;
    }

    private static void clear(ServerPlayer player) {
        if (COUNTDOWN.remove(player.getUUID()) != null) {
            player.connection.send(new ClientboundClearTitlesPacket(false));
        }
    }

    private static void sendWarning(ServerPlayer player, int secondsLeft) {
        // stay=30 тиков > 20: титр не гаснет между ежесекундными обновлениями.
        player.connection.send(new ClientboundSetTitlesAnimationPacket(0, 30, 5));
        player.connection.send(new ClientboundSetTitleTextPacket(
                Component.translatable("basezone.warning.title")
                        .withStyle(ChatFormatting.RED)));
        player.connection.send(new ClientboundSetSubtitleTextPacket(
                Component.translatable("basezone.warning.subtitle", secondsLeft)
                        .withStyle(ChatFormatting.YELLOW)));
    }

    private static void kill(ServerPlayer player, ServerLevel level, String zoneOwner) {
        player.connection.send(new ClientboundClearTitlesPacket(false));
        DamageSource source = level.damageSources().source(BASE_ZONE_DAMAGE);
        player.hurt(source, Float.MAX_VALUE);
        ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                ru.liko.pjmbasemod.common.logging.LogCategory.BASEZONE,
                player.getGameProfile().getName() + " погиб в базовой зоне команды " + zoneOwner);
    }
}
