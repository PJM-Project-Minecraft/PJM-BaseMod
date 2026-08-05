package ru.liko.pjmbasemod.common.missile;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.basezone.BaseZoneManager;
import ru.liko.pjmbasemod.common.compat.SbwMissileCompat;
import ru.liko.pjmbasemod.common.entity.StrategicMissileEntity;
import ru.liko.pjmbasemod.common.faction.FactionCommanderService;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.logging.LogCategory;
import ru.liko.pjmbasemod.common.logging.PjmActionLogger;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.MissileAlertPacket;
import ru.liko.pjmbasemod.common.network.packet.MissileCatalogSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.MissileStrikeActionPacket;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Авторитетный серверный интерфейс заказа стратегических ракетных ударов. */
public final class MissileStrikeManager {

    private static final double REQUIRED_OBSERVER_DISTANCE = 192.0;
    private static final double BASE_SAFETY_BUFFER = 6.0;

    /**
     * Псевдо-id ракеты для общего на фракцию кулдауна командирского удара
     * ({@code commander.strikeCooldownMinutes}). Живёт в той же
     * {@link MissileStrikeSavedData}, что и покомпонентные кулдауны, — ключ
     * {@code команда|@commander} с настоящим id ракеты не столкнётся.
     */
    private static final String FACTION_COOLDOWN_KEY = "@commander";

    private MissileStrikeManager() {}

    private static int ticketRefreshCounter;

    /**
     * Раз в секунду продлевает chunk-тикеты всех живых ракет. Ракета в непрогруженном
     * чанке не тикает и не может продлить тикет сама (тикет живёт 100 тиков) — на
     * сервере с холодными чанками по маршруту это оставляло её висеть навечно.
     */
    public static void onServerTick(MinecraftServer server) {
        if (++ticketRefreshCounter < 20) return;
        ticketRefreshCounter = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof StrategicMissileEntity missile && !missile.isRemoved()) {
                    missile.refreshChunkTicket(level);
                }
            }
        }
    }

    public static void handleAction(ServerPlayer player, MissileStrikeActionPacket packet) {
        if (player == null || packet == null) return;
        if (packet.action() == MissileStrikeActionPacket.Action.REQUEST) {
            sendCatalog(player);
            return;
        }
        launch(player, packet.missileId(), packet.x(), packet.z());
    }

    public static void sendCatalog(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        String teamId = authorizedTeam(player);
        boolean authorized = teamId != null;
        boolean admin = isAdmin(player);
        boolean active = authorized && hasActiveStrike(server, teamId);
        MissileStrikeSavedData cooldowns = MissileStrikeSavedData.get(server);
        long now = System.currentTimeMillis();

        List<MissileCatalogSyncPacket.Entry> entries = new ArrayList<>();
        for (MissileDefinition definition : MissileRegistry.get().all()) {
            if (!definition.enabled()) continue;
            // Сортировка по командам: чужие ракеты не видны (OP видит все).
            if (!admin && !definition.availableFor(teamId)) continue;
            // Общий на фракцию кулдаун гейтит любую ракету, поэтому в каталоге показываем
            // больший из двух остатков — иначе кнопка выглядела бы доступной и отказывала.
            long remaining = authorized && !admin
                    ? Math.max(cooldowns.remainingSeconds(teamId, definition.id(), now),
                               cooldowns.remainingSeconds(teamId, FACTION_COOLDOWN_KEY, now))
                    : 0L;
            entries.add(new MissileCatalogSyncPacket.Entry(
                    definition.id(), definition.displayName(), definition.translationKey(),
                    definition.cooldownSeconds(), remaining,
                    definition.flightSeconds(), definition.radius(),
                    definition.trajectoryType() == MissileDefinition.Trajectory.BALLISTIC));
        }
        PjmNetworking.sendToPlayer(player, new MissileCatalogSyncPacket(
                authorized, SbwMissileCompat.available(), active, List.copyOf(entries)));
    }

    private static void launch(ServerPlayer player, String missileId, int x, int z) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        String teamId = authorizedTeam(player);
        if (teamId == null) {
            reject(player, "gui.pjmbasemod.missile.error.permission");
            return;
        }
        if (!SbwMissileCompat.available()) {
            reject(player, "gui.pjmbasemod.missile.error.sbw");
            return;
        }

        MissileDefinition definition = MissileRegistry.get().find(missileId);
        if (definition == null || !definition.enabled()) {
            reject(player, "gui.pjmbasemod.missile.error.unknown");
            return;
        }
        boolean admin = isAdmin(player);
        if (!admin && !definition.availableFor(teamId)) {
            reject(player, "gui.pjmbasemod.missile.error.unknown");
            return;
        }
        if (hasActiveStrike(server, teamId)) {
            reject(player, "gui.pjmbasemod.missile.error.active");
            return;
        }

        long now = System.currentTimeMillis();
        MissileStrikeSavedData cooldowns = MissileStrikeSavedData.get(server);
        long remaining = cooldowns.remainingSeconds(teamId, definition.id(), now);
        if (!admin && remaining > 0) {
            player.displayClientMessage(Component.translatable(
                    "gui.pjmbasemod.missile.error.cooldown", remaining), true);
            sendCatalog(player);
            return;
        }
        // Общий кулдаун фракции: после удара следующий заказывает не только тот же командир,
        // но и любой его сменщик. OP им не связан.
        long factionRemaining = cooldowns.remainingSeconds(teamId, FACTION_COOLDOWN_KEY, now);
        if (!admin && factionRemaining > 0) {
            player.displayClientMessage(Component.translatable(
                    "gui.pjmbasemod.missile.error.faction_cooldown",
                    (factionRemaining + 59L) / 60L, factionRemaining), true);
            sendCatalog(player);
            return;
        }

        ServerLevel level = player.serverLevel();
        BlockPos column = new BlockPos(x, level.getMinBuildHeight(), z);
        if (!level.getWorldBorder().isWithinBounds(column)) {
            reject(player, "gui.pjmbasemod.missile.error.border");
            return;
        }
        if (!level.hasChunkAt(column)) {
            reject(player, "gui.pjmbasemod.missile.error.unloaded");
            return;
        }
        int targetY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        Vec3 target = new Vec3(x + 0.5, targetY + 0.2, z + 0.5);
        if (!admin && !hasObserverNear(level, target)) {
            reject(player, "gui.pjmbasemod.missile.error.no_observer");
            return;
        }

        String dimension = level.dimension().location().toString();
        double protectedRadius = definition.radius() * 2.0 + BASE_SAFETY_BUFFER;
        if (BaseZoneManager.intersectsProtectedStrikeArea(
                server, dimension, target.x, target.z, protectedRadius)) {
            reject(player, "gui.pjmbasemod.missile.error.basezone");
            return;
        }

        StrategicMissileEntity missile = PjmEntities.STRATEGIC_MISSILE.get().create(level);
        if (missile == null) {
            reject(player, "gui.pjmbasemod.missile.error.spawn");
            return;
        }

        Vec3 start = chooseStart(level, target, definition);
        // addFreshEntity требует загруженный стартовый чанк; дальше сущность ведёт короткий runtime-ticket.
        level.getChunk(BlockPos.containing(start));
        missile.configure(definition, teamId, player.getUUID(), start, target);
        if (!level.addFreshEntity(missile)) {
            reject(player, "gui.pjmbasemod.missile.error.spawn");
            return;
        }

        cooldowns.startCooldown(teamId, definition.id(), definition.cooldownSeconds(), now);
        cooldowns.startCooldown(teamId, FACTION_COOLDOWN_KEY,
                Config.getCommanderStrikeCooldownMinutes() * 60, now);
        notifyLaunch(server, level, player, teamId, definition, target);
        PjmActionLogger.instance().logSubsystem(LogCategory.FACTION,
                "Ракетный удар: " + player.getScoreboardName() + " [" + teamId + "] запустил "
                        + definition.id() + " по " + x + "," + z + " в " + dimension);
        sendCatalog(player);
    }

    private static Vec3 chooseStart(ServerLevel level, Vec3 target, MissileDefinition definition) {
        double angle = level.random.nextDouble() * Math.PI * 2.0;
        double x = target.x + Math.cos(angle) * definition.spawnDistance();
        double z = target.z + Math.sin(angle) * definition.spawnDistance();
        // getHeight на непрогруженном чанке возвращает minBuildHeight — ракета родилась бы
        // под землёй/в горе и детонировала на первом тике. Один sync-load чанка спавна.
        level.getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                (int) Math.floor(x), (int) Math.floor(z));
        double y;
        if (definition.trajectoryType() == MissileDefinition.Trajectory.BALLISTIC) {
            // Старт не ниже рельефа точки спавна, иначе ракета рождается в горе и детонирует на первом тике.
            y = Math.min(level.getMaxBuildHeight() - 16.0, Math.max(surface + 8.0, target.y + 40.0));
        } else {
            y = Math.min(level.getMaxBuildHeight() - 8.0, surface + definition.cruiseHeight());
        }
        return new Vec3(x, y, z);
    }

    private static void notifyLaunch(MinecraftServer server, ServerLevel level, ServerPlayer commander,
                                     String teamId, MissileDefinition definition, Vec3 target) {
        // Своей команде — мгновенно: уведомление с названием ракеты + зона поражения на карте.
        // Остальным алерт уйдёт с задержкой из StrategicMissileEntity#sendEnemyAlert.
        Component missileName = displayName(definition);
        PjmNetworking.sendToTeam(server, teamId, new NotificationPacket(
                Component.translatable("gui.pjmbasemod.missile.launch.title"),
                Component.translatable("gui.pjmbasemod.missile.launch.subtitle", missileName,
                        (int) target.x, (int) target.z, definition.flightSeconds()),
                0xE6A640, 5000L));
        PjmNetworking.sendToTeam(server, teamId, new MissileAlertPacket(
                level.dimension().location().toString(), target.x, target.z,
                definition.radius(), missileName.getString(), true));
    }

    private static Component displayName(MissileDefinition definition) {
        return definition.translationKey().isBlank()
                ? Component.literal(definition.displayName())
                : Component.translatableWithFallback(definition.translationKey(), definition.displayName());
    }

    private static boolean hasObserverNear(ServerLevel level, Vec3 target) {
        double maxSq = REQUIRED_OBSERVER_DISTANCE * REQUIRED_OBSERVER_DISTANCE;
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator() && player.distanceToSqr(target) <= maxSq) return true;
        }
        return false;
    }

    private static boolean hasActiveStrike(MinecraftServer server, String teamId) {
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof StrategicMissileEntity missile
                        && !missile.isRemoved() && teamId.equals(missile.getTeamId())) return true;
            }
        }
        return false;
    }

    public static void clearAll(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            List<StrategicMissileEntity> missiles = new ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof StrategicMissileEntity missile) missiles.add(missile);
            }
            missiles.forEach(Entity::discard);
        }
        MissileStrikeSavedData.get(server).clearAll();
    }

    @Nullable
    private static String authorizedTeam(ServerPlayer player) {
        if (denied(player)) return null;
        String commanderTeam = FactionCommanderService.activeCommanderTeam(player);
        if (commanderTeam != null) return commanderTeam;
        return isAdmin(player) ? Teams.resolvePlayerTeamId(player) : null;
    }

    /** OP-привилегия на ракеты: доступ без роли, без цены, кулдауна и наблюдателя. */
    private static boolean isAdmin(ServerPlayer player) {
        return player.hasPermissions(2) && !denied(player);
    }

    /** Персональный запрет из {@code faction.missileDeniedPlayers} — сильнее опки и роли командира. */
    private static boolean denied(ServerPlayer player) {
        return Config.isMissileLaunchDenied(player.getScoreboardName());
    }

    private static void reject(ServerPlayer player, String translationKey) {
        player.displayClientMessage(Component.translatable(translationKey), true);
        sendCatalog(player);
    }
}
