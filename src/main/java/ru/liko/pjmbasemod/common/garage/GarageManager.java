package ru.liko.pjmbasemod.common.garage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.NotebookEntity;
import ru.liko.pjmbasemod.common.faction.BrigService;
import ru.liko.pjmbasemod.common.faction.SupplyApprovalManager;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.GarageSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenGaragePacket;
import ru.liko.pjmbasemod.common.network.packet.SpawnPointOptionsPacket;
import ru.liko.pjmbasemod.common.network.packet.StoreOptionsPacket;
import net.minecraft.server.MinecraftServer;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.tutorial.TutorialManager;
import ru.liko.pjmbasemod.common.tutorial.TutorialStep;
import ru.liko.pjmbasemod.common.warehouse.WarehousePoolCategory;
import ru.liko.pjmbasemod.common.warehouse.WarehouseSavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверная логика системы гаража: открытие GUI, сборка (крафт), спавн и возврат техники.
 */
public final class GarageManager {

    private static final int TERMINAL_COMMAND_RADIUS = 12;
    /** Радиус, в котором действия из открытого GUI ещё считаются «у терминала». */
    private static final int TERMINAL_USE_RADIUS = 16;
    private static final int TERMINAL_STORAGE_FALLBACK_RADIUS = 32;
    private static final int PLAYER_STORE_SEARCH_RADIUS = 48;
    private static final Set<String> SBW_NAMESPACES = Set.of("superbwarfare", "superb_warfare", "sbw");

    /** Конкретный гараж, от которого игрок сейчас работает. */
    private record Session(ServerLevel level, GarageTerminalSettings settings, boolean terminalBacked) {}

    private record StoredTarget(Entity entity, @Nullable VehicleDefinition def, ResourceLocation typeId,
                                @Nullable Session session) {}

    /** Меню выбора точки спавна, отправленное игроку: терминал, техника и список точек на момент отправки. */
    private record SpawnChoice(Session session, UUID instanceId, List<GarageSpawnPoint> points) {}

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    /** Терминал, о котором игроку уже сообщено как о цели правки (чтобы не спамить каждой командой). */
    private static final Map<UUID, UUID> EDIT_TARGET = new ConcurrentHashMap<>();
    /** Тип гаража, открытого игроком сейчас (определяет, какую технику показывать в снимке). */
    private static final Map<UUID, GarageType> OPEN_TYPE = new ConcurrentHashMap<>();
    /** Отправленные меню выбора точки спавна: индекс из ответа клиента валиден только для них. */
    private static final Map<UUID, SpawnChoice> SPAWN_CHOICES = new ConcurrentHashMap<>();
    /** Счётчик серверных тиков: очередь сборки проверяется раз в секунду. */
    private static int assemblyTickCounter;

    private GarageManager() {}

    /**
     * Ключ гаража для игрока. Терминал текущей сессии привязан к именованному гаражу →
     * его пул ({@code garage:<id>}). Иначе: игрок в команде → общий гараж команды
     * ({@code team:<id>}), без команды → личный ({@code player:<uuid>}).
     */
    private static String garageKey(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        String bound = session == null ? "" : session.settings().garageId();
        if (!bound.isEmpty() && GarageSavedData.get(player.server).namedExists(bound)) {
            return GarageSavedData.namedKey(bound);
        }
        return defaultGarageKey(player);
    }

    /** Пул команды игрока (личный — если он без команды), без учёта открытого терминала. */
    private static String defaultGarageKey(ServerPlayer player) {
        String teamId = Teams.resolvePlayerTeamId(player);
        return teamId == null || teamId.isBlank()
                ? GarageSavedData.playerKey(player.getUUID())
                : GarageSavedData.teamKey(teamId);
    }

    /** true — терминал сессии привязан к гаражу чужой фракции; игроку уже отправлен отказ. */
    private static boolean deniedFor(ServerPlayer player, @Nullable Session session) {
        String bound = session == null ? "" : session.settings().garageId();
        if (bound.isEmpty()) return false;
        String owner = GarageSavedData.get(player.server).namedTeam(bound);
        if (owner == null || owner.isBlank()) return false;
        if (GaragePermissions.can(player, GaragePermissions.ADMIN)) return false;
        if (owner.equals(Teams.resolvePlayerTeamId(player))) return false;
        player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.faction_locked",
                Teams.displayName(player.server, owner)));
        return true;
    }

    /**
     * Проверка доступа к гаражу текущей сессии: гауптвахта, система включена и гараж не чужой.
     *
     * <p>Гейт на гауптвахту здесь, а не только в {@link #garageActionDenied}: {@code storeVehicle}
     * и {@code handleStoreSelected} (сдача техники) зовут именно этот метод напрямую, минуя
     * {@code garageActionDenied} — сидящий иначе мог бы сдать технику в обход блокировки.</p>
     */
    private static boolean garageAccessDenied(ServerPlayer player) {
        if (BrigService.isJailed(player)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.brig.blocked"));
            return true;
        }
        if (!Config.isGarageEnabled()) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.disabled"));
            return true;
        }
        return deniedFor(player, SESSIONS.get(player.getUUID()));
    }

    /**
     * Гейт действий из открытого GUI (сборка, выезд, ремонт, распил): доступ + игрок всё ещё у терминала.
     *
     * <p>Сессия живёт до открытия другого терминала, а пакета закрытия GUI нет — без проверки
     * дистанции можно было уехать на другой конец карты и продолжать выгонять технику на базе.</p>
     */
    private static boolean garageActionDenied(ServerPlayer player) {
        if (garageAccessDenied(player)) {
            return true;
        }
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.terminalBacked() && !withinTerminalReach(player, session)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.too_far"));
            return true;
        }
        return false;
    }

    /** true — игрок в измерении терминала сессии и в радиусе {@link #TERMINAL_USE_RADIUS} от него. */
    private static boolean withinTerminalReach(ServerPlayer player, Session session) {
        if (session.level() != player.serverLevel()) return false;
        return Vec3.atCenterOf(session.settings().terminalPos()).distanceToSqr(player.position())
                <= (double) TERMINAL_USE_RADIUS * TERMINAL_USE_RADIUS;
    }

    // ---------------------------------------------------------------- открытие GUI

    public static void openGarage(ServerPlayer player, NotebookEntity terminal) {
        if (!Config.isGarageEnabled()) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.disabled"));
            return;
        }
        Session session = sessionFor(terminal);
        if (deniedFor(player, session)) {
            return;
        }
        SESSIONS.put(player.getUUID(), session);
        OPEN_TYPE.put(player.getUUID(), terminal.getGarageType());
        PjmNetworking.sendToPlayer(player, new OpenGaragePacket(buildSnapshot(player)));
    }

    public static void openGarageAtPlayer(ServerPlayer player) {
        openGarageAtPlayer(player, GarageType.GROUND);
    }

    public static void openGarageAtPlayer(ServerPlayer player, GarageType type) {
        if (!Config.isGarageEnabled()) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.disabled"));
            return;
        }
        SESSIONS.put(player.getUUID(), fallbackSession(player));
        OPEN_TYPE.put(player.getUUID(), type == null ? GarageType.GROUND : type);
        PjmNetworking.sendToPlayer(player, new OpenGaragePacket(buildSnapshot(player)));
    }

    /** Сессии живут только в памяти: на выходе игрока они не должны переживать релог. */
    public static void onPlayerLogout(UUID playerId) {
        SESSIONS.remove(playerId);
        OPEN_TYPE.remove(playerId);
        SPAWN_CHOICES.remove(playerId);
        EDIT_TARGET.remove(playerId);
    }

    private static void resync(ServerPlayer player) {
        PjmNetworking.sendToPlayer(player, new GarageSyncPacket(buildSnapshot(player)));
    }

    // ---------------------------------------------------------------- настройка точек

    public static boolean setSpawnPoint(ServerPlayer player) {
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }

        BlockPos pos = player.blockPosition().immutable();
        float yaw = player.getYRot();
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .setSpawn(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), pos, yaw);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Точка спавна гаража сохранена: " + formatPos(pos) + ", yaw " + Math.round(yaw)));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.6F, 1.25F);
        return true;
    }

    public static boolean setSpawnPoint(ServerPlayer player, String direction) {
        Float yaw = yawFromDirection(direction);
        if (yaw == null) {
            player.sendSystemMessage(Component.literal("Неизвестное направление: " + direction + ". Используй north, east, south или west."));
            return false;
        }

        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }

        BlockPos pos = player.blockPosition().immutable();
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .setSpawn(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), pos, yaw);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Точка спавна гаража сохранена: " + formatPos(pos)
                + ", направление " + normalizedDirection(direction)));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.6F, 1.25F);
        return true;
    }

    public static boolean setSpawnFacing(ServerPlayer player) {
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }

        float yaw = player.getYRot();
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .setSpawnYaw(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), yaw);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Направление спавна гаража сохранено: yaw " + Math.round(yaw)));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.55F, 1.4F);
        return true;
    }

    public static boolean setSpawnFacing(ServerPlayer player, String direction) {
        Float yaw = yawFromDirection(direction);
        if (yaw == null) {
            player.sendSystemMessage(Component.literal("Неизвестное направление: " + direction + ". Используй north, east, south или west."));
            return false;
        }

        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }

        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .setSpawnYaw(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), yaw);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Направление спавна гаража сохранено: " + normalizedDirection(direction)));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.55F, 1.4F);
        return true;
    }

    public static boolean addSpawnPoint(ServerPlayer player) {
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }
        BlockPos pos = player.blockPosition().immutable();
        float yaw = player.getYRot();
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .addSpawnPoint(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), pos, yaw);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Точка спавна №" + settings.spawnPoints().size()
                + " добавлена: " + formatPos(pos) + ", yaw " + Math.round(yaw)));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.6F, 1.25F);
        return true;
    }

    public static boolean addSpawnPoint(ServerPlayer player, String direction) {
        Float yaw = yawFromDirection(direction);
        if (yaw == null) {
            player.sendSystemMessage(Component.literal("Неизвестное направление: " + direction + ". Используй north, east, south или west."));
            return false;
        }
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }
        BlockPos pos = player.blockPosition().immutable();
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .addSpawnPoint(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), pos, yaw);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Точка спавна №" + settings.spawnPoints().size()
                + " добавлена: " + formatPos(pos) + ", направление " + normalizedDirection(direction)));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.6F, 1.25F);
        return true;
    }

    public static boolean listSpawnPoints(ServerPlayer player) {
        Session session = editableSession(player);
        if (session == null) {
            session = SESSIONS.get(player.getUUID());
        }
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }
        GarageTerminalSettings settings = session.settings();
        List<GarageSpawnPoint> points = settings.spawnPoints();
        if (points.isEmpty()) {
            player.sendSystemMessage(Component.literal("Точек спавна нет (дефолт над терминалом: "
                    + formatPos(settings.resolvedSpawnPos()) + ")."));
            return true;
        }
        player.sendSystemMessage(Component.literal("Точки спавна гаража " + shortId(settings.terminalId()) + ":"));
        ServerLevel level = session.level();
        for (int i = 0; i < points.size(); i++) {
            GarageSpawnPoint point = points.get(i);
            String state = isSpawnPointFree(level, point) ? "свободна" : "занята";
            player.sendSystemMessage(Component.literal(" " + (i + 1) + ") " + formatPos(point.pos())
                    + ", yaw " + Math.round(point.yaw()) + " — " + state));
        }
        return true;
    }

    public static boolean removeSpawnPoint(ServerPlayer player, int number) {
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }
        GarageTerminalSettings current = session.settings();
        int size = current.spawnPoints().size();
        if (number < 1 || number > size) {
            player.sendSystemMessage(Component.literal("Нет точки спавна №" + number + " (всего " + size + ")."));
            return false;
        }
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .removeSpawnPoint(current.terminalId(), session.level(), current.terminalPos(),
                        current.terminalYaw(), number - 1);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Точка спавна №" + number + " удалена (осталось "
                + settings.spawnPoints().size() + ")."));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.55F, 1.0F);
        return true;
    }

    public static boolean clearSpawnPoints(ServerPlayer player) {
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .clearSpawnPoints(session.settings().terminalId(), session.level(),
                        session.settings().terminalPos(), session.settings().terminalYaw());
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Все точки спавна гаража очищены (дефолт над терминалом)."));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.55F, 0.9F);
        return true;
    }

    /** Привязывает выбранный терминал к именованному гаражу (админ-команда). */
    public static boolean bindTerminal(ServerPlayer player, String garageId) {
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }
        if (!GarageSavedData.get(player.server).namedExists(garageId)) {
            player.sendSystemMessage(Component.literal("Гараж '" + garageId
                    + "' не найден. Создай его: /pjm garage create " + garageId));
            return false;
        }
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .setGarageId(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), garageId);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Терминал " + shortId(settings.terminalId())
                + " привязан к гаражу '" + garageId + "'."));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.6F, 1.25F);
        return true;
    }

    /** Отвязывает выбранный терминал от именованного гаража. */
    public static boolean unbindTerminal(ServerPlayer player) {
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .setGarageId(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), "");
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Терминал " + shortId(settings.terminalId())
                + " отвязан от именованного гаража (снова общий пул команды)."));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.55F, 0.9F);
        return true;
    }

    public static boolean setStoragePoint(ServerPlayer player) {
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }

        BlockPos pos = player.blockPosition().immutable();
        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .setStorage(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), pos);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Точка хранения гаража сохранена: " + formatPos(pos)));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.6F, 1.1F);
        return true;
    }

    public static boolean setStorageRadius(ServerPlayer player, int radius) {
        Session session = editableSession(player);
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }

        GarageTerminalSettings settings = GarageTerminalSavedData.get(player.server)
                .setStorageRadius(session.settings().terminalId(), session.level(), session.settings().terminalPos(),
                        session.settings().terminalYaw(), radius);
        SESSIONS.put(player.getUUID(), new Session(session.level(), settings, true));
        player.sendSystemMessage(Component.literal("Радиус зоны хранения гаража сохранён: " + settings.storageRadius()));
        playGarageSound(player, SoundEvents.LEVER_CLICK, 0.55F, 1.35F);
        return true;
    }

    public static boolean showPointInfo(ServerPlayer player) {
        Session session = editableSession(player);
        if (session == null) {
            session = SESSIONS.get(player.getUUID());
        }
        if (session == null) {
            player.sendSystemMessage(Component.literal("Открой нужный терминал гаража или встань рядом с ним."));
            return false;
        }

        GarageTerminalSettings settings = session.settings();
        player.sendSystemMessage(Component.literal("Гараж " + shortId(settings.terminalId()) + ":"));
        player.sendSystemMessage(Component.literal(" именованный гараж: "
                + (settings.garageId().isEmpty() ? "не привязан (общий пул команды)" : "'" + settings.garageId() + "'")));
        player.sendSystemMessage(Component.literal(" терминал: " + formatPos(settings.terminalPos()) + " [" + settings.dimension() + "]"));
        int pointCount = settings.spawnPoints().size();
        player.sendSystemMessage(Component.literal(" спавн: " + formatPos(settings.resolvedSpawnPos())
                + ", yaw " + Math.round(settings.spawnYaw())
                + (pointCount > 1 ? " (точек: " + pointCount + ", см. /pjm garage spawn list)"
                        : pointCount == 0 ? " (дефолт над терминалом)" : "")));
        player.sendSystemMessage(Component.literal(" хранение: " + formatPos(settings.resolvedStoragePos()) + ", радиус " + settings.storageRadius()));
        return true;
    }

    // ---------------------------------------------------------------- крафт

    public static void handleCraft(ServerPlayer player, String defId) {
        if (!GaragePermissions.can(player, GaragePermissions.CRAFT)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_permission_craft"));
            return;
        }
        if (garageActionDenied(player)) {
            return;
        }
        VehicleDefinition def = VehicleRegistry.get().get(defId);
        if (def == null) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.unknown_vehicle", defId));
            return;
        }
        // Тип терминала клиенту не доверяем: каталог фильтруется в снимке, но пакет может прийти любой.
        if (def.garageType() != openTypeOf(player)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.wrong_garage_type",
                    Component.translatable(def.garageType().translationKey())));
            return;
        }
        if (!canUseVehicle(player, def)) {
            return;
        }
        if (def.entityTypeId() == null || resolveType(def.entityTypeId()) == null) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.entity_missing", def.entityTypeString()));
            return;
        }
        if (!canAfford(player, def)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.not_enough_resources"));
            resync(player);
            return;
        }

        // Дорогая техника — только с санкции командира. Проверка стоит после canAfford,
        // чтобы игрока не отправляли ждать одобрения ради отказа по ресурсам.
        if (SupplyApprovalManager.gate(player, SupplyApprovalManager.Kind.GARAGE_CRAFT, def.id(),
                def.displayName(), def.supplyCost(), def.requiresApproval())) {
            resync(player);
            return;
        }

        // Слоты сборки на тип гаража: ремонты слоты не занимают, наземка не блокирует авиацию.
        List<GarageSavedData.PendingCraft> building = pendingCraftsOfType(player, def.garageType());
        if (building.size() >= Config.getGarageAssemblySlots()) {
            GarageSavedData.PendingCraft soonest = building.get(0);
            for (GarageSavedData.PendingCraft craft : building) {
                if (craft.finishTick() < soonest.finishTick()) soonest = craft;
            }
            player.sendSystemMessage(busyMessage(player.server, soonest));
            resync(player);
            return;
        }

        // Для мгновенной сборки NBT строится ДО списаний, чтобы сбой не съедал ресурсы.
        CompoundTag instantNbt = null;
        if (def.assemblyTime() <= 0) {
            instantNbt = buildDefaultNbt(player.serverLevel(), def);
            if (instantNbt == null) {
                player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.entity_missing", def.entityTypeString()));
                return;
            }
        }

        if (!chargeSupplyCost(player, def)) {
            resync(player);
            return;
        }
        consumeCost(player, def);

        // assemblyTime > 0 — техника уходит в очередь сборки и попадёт в гараж по таймеру.
        if (def.assemblyTime() > 0) {
            long finishTick = player.server.overworld().getGameTime() + def.assemblyTime() * 20L;
            GarageSavedData.get(player.server).addPending(garageKey(player),
                    GarageSavedData.PendingCraft.craft(UUID.randomUUID(), def.id(), player.getUUID(), finishTick));
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.assembly_started",
                    def.displayName(), formatDuration(def.assemblyTime())));
            playGarageSound(player, SoundEvents.SMITHING_TABLE_USE, 0.9F, 0.95F);
            resync(player);
            return;
        }

        StoredVehicle stored = StoredVehicle.create(def.id(), def.displayName(), instantNbt);
        GarageSavedData.get(player.server).add(garageKey(player), stored);
        player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.crafted", def.displayName()));
        playGarageSound(player, SoundEvents.SMITHING_TABLE_USE, 0.9F, 0.95F);
        resync(player);
    }

    /** Тип гаража, открытого игроком (наземный по умолчанию). */
    private static GarageType openTypeOf(ServerPlayer player) {
        return OPEN_TYPE.getOrDefault(player.getUUID(), GarageType.GROUND);
    }

    /** Списывает {@code supplyCost} со склада фракции. false — не вышло, отказ уже отправлен. OP не платит. */
    private static boolean chargeSupplyCost(ServerPlayer player, VehicleDefinition def) {
        int cost = def.supplyCost();
        if (cost <= 0 || GaragePermissions.can(player, GaragePermissions.ADMIN)) return true;
        WarehouseSavedData stock = WarehouseSavedData.get(player.server);
        String warehouseId = warehouseForTeam(Teams.resolvePlayerTeamId(player));
        if (warehouseId.isBlank() || !stock.exists(warehouseId)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_warehouse"));
            return false;
        }
        if (!stock.trySpend(warehouseId, WarehousePoolCategory.SUPPLY, cost)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_supply", cost));
            return false;
        }
        return true;
    }

    /** Склад фракции — та же привязка, что у пассивного дохода точек и ракетных ударов. */
    private static String warehouseForTeam(@Nullable String teamId) {
        if (teamId == null) return "";
        return Config.getCapturePointWarehouseByTeam().getOrDefault(teamId.toLowerCase(Locale.ROOT), "");
    }

    /** Незавершённые сборки этого типа гаража в текущем гараже игрока. Ремонты не считаются. */
    private static List<GarageSavedData.PendingCraft> pendingCraftsOfType(ServerPlayer player, GarageType type) {
        List<GarageSavedData.PendingCraft> result = new ArrayList<>();
        for (GarageSavedData.PendingCraft craft : GarageSavedData.get(player.server).pendingOf(garageKey(player))) {
            if (craft.isRepair()) continue;
            VehicleDefinition pendingDef = VehicleRegistry.get().get(craft.defId());
            // Определение пропало — такую сборку отменит ближайший тик, слот она не занимает.
            if (pendingDef == null) continue;
            if (pendingDef.garageType() == type) result.add(craft);
        }
        return result;
    }

    /** Сообщение «уже идёт сборка»: что собирается, кто запустил и сколько осталось. */
    private static Component busyMessage(MinecraftServer server, GarageSavedData.PendingCraft craft) {
        VehicleDefinition def = VehicleRegistry.get().get(craft.defId());
        String vehicle = def == null ? craft.defId() : def.displayName();
        long remainingTicks = Math.max(0L, craft.finishTick() - server.overworld().getGameTime());
        String remaining = formatDuration((int) ((remainingTicks + 19L) / 20L));
        return Component.translatable("gui.pjmbasemod.garage.assembly_busy_detail",
                vehicle, requesterName(server, craft.requester()), remaining);
    }

    /** Ник игрока по UUID: онлайн, иначе кэш профилей, иначе «?». */
    private static String requesterName(MinecraftServer server, UUID uuid) {
        ServerPlayer online = server.getPlayerList().getPlayer(uuid);
        if (online != null) return online.getGameProfile().getName();
        return server.getProfileCache() == null ? "?"
                : server.getProfileCache().get(uuid).map(p -> p.getName()).orElse("?");
    }

    /** Онлайн-игроки, которых касаются события гаража с данным ключом (для уведомлений). */
    private static List<ServerPlayer> garageAudience(MinecraftServer server, String key, UUID requester) {
        String team = null;
        if (key.startsWith(GarageSavedData.TEAM_KEY_PREFIX)) {
            team = key.substring(GarageSavedData.TEAM_KEY_PREFIX.length());
        } else if (key.startsWith(GarageSavedData.NAMED_KEY_PREFIX)) {
            String owner = GarageSavedData.get(server)
                    .namedTeam(key.substring(GarageSavedData.NAMED_KEY_PREFIX.length()));
            if (owner != null && !owner.isBlank()) team = owner;
        }
        List<ServerPlayer> result = new ArrayList<>();
        if (team != null) {
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                if (team.equals(Teams.resolvePlayerTeamId(online))) result.add(online);
            }
            return result;
        }
        ServerPlayer online = server.getPlayerList().getPlayer(requester);
        if (online != null) result.add(online);
        return result;
    }

    /** Готовность сборки/ремонта: сообщение, звук и resync всем причастным (вся фракция, не только заказчик). */
    private static void notifyGarageAudience(MinecraftServer server, String key, UUID requester, Component message) {
        for (ServerPlayer online : garageAudience(server, key, requester)) {
            online.sendSystemMessage(message);
            playGarageSound(online, SoundEvents.ANVIL_USE, 0.7F, 1.1F);
            resync(online);
        }
    }

    /** Раз в секунду достраивает технику с вышедшим таймером сборки и выдаёт починенную из ремонта. */
    public static void onServerTick(MinecraftServer server) {
        if (++assemblyTickCounter < 20) return;
        assemblyTickCounter = 0;

        GarageSavedData data = GarageSavedData.get(server);
        long now = server.overworld().getGameTime();
        for (Map.Entry<String, List<GarageSavedData.PendingCraft>> entry : data.pendingAll().entrySet()) {
            for (GarageSavedData.PendingCraft craft : entry.getValue()) {
                if (craft.finishTick() > now) continue;
                data.removePending(entry.getKey(), craft.id());

                if (craft.isRepair()) {
                    data.add(entry.getKey(), StoredVehicle.create(craft.defId(), craft.storedName(),
                            craft.repairNbt().copy()));
                    notifyGarageAudience(server, entry.getKey(), craft.requester(),
                            Component.translatable("gui.pjmbasemod.garage.repair_done", craft.storedName()));
                    continue;
                }

                VehicleDefinition def = VehicleRegistry.get().get(craft.defId());
                CompoundTag nbt = def == null || def.entityTypeId() == null
                        ? null : buildDefaultNbt(server.overworld(), def);
                if (nbt == null) {
                    Pjmbasemod.LOGGER.warn("Garage: сборка '{}' отменена — определение или тип сущности недоступны.",
                            craft.defId());
                    // Ресурсы уже списаны и не возвращаются — молчать об этом нельзя.
                    notifyGarageAudience(server, entry.getKey(), craft.requester(),
                            Component.translatable("gui.pjmbasemod.garage.assembly_cancelled", craft.defId()));
                    continue;
                }
                data.add(entry.getKey(), StoredVehicle.create(def.id(), def.displayName(), nbt));
                notifyGarageAudience(server, entry.getKey(), craft.requester(),
                        Component.translatable("gui.pjmbasemod.garage.assembly_done", def.displayName()));
            }
        }
    }

    /** Кнопка «починить сейчас»: завершает ремонт мгновенно за очки SUPPLY склада фракции. */
    public static void handleInstantRepair(ServerPlayer player, UUID entryId) {
        // Ремонт за очки — производственное действие, право то же, что у сборки.
        if (!GaragePermissions.can(player, GaragePermissions.CRAFT)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_permission_craft"));
            return;
        }
        if (garageActionDenied(player)) return;
        int costFull = Config.getGarageRepairInstantCostFull();
        if (costFull <= 0) return;
        String key = garageKey(player);
        GarageSavedData data = GarageSavedData.get(player.server);
        GarageSavedData.PendingCraft target = null;
        for (GarageSavedData.PendingCraft craft : data.pendingOf(key)) {
            if (craft.isRepair() && craft.id().equals(entryId)) {
                target = craft;
                break;
            }
        }
        if (target == null) {
            resync(player);
            return;
        }
        if (!GaragePermissions.can(player, GaragePermissions.ADMIN)) {
            int cost = instantRepairCost(player.server, target);
            WarehouseSavedData stock = WarehouseSavedData.get(player.server);
            String warehouseId = warehouseForTeam(Teams.resolvePlayerTeamId(player));
            if (warehouseId.isBlank() || !stock.exists(warehouseId)
                    || !stock.trySpend(warehouseId, WarehousePoolCategory.SUPPLY, cost)) {
                player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_supply", cost));
                return;
            }
        }
        data.removePending(key, target.id());
        data.add(key, StoredVehicle.create(target.defId(), target.storedName(), target.repairNbt().copy()));
        notifyGarageAudience(player.server, key, target.requester(),
                Component.translatable("gui.pjmbasemod.garage.repair_done", target.storedName()));
    }

    /** Стоимость мгновенного ремонта: пропорциональна оставшемуся времени, минимум 1 очко. */
    private static int instantRepairCost(MinecraftServer server, GarageSavedData.PendingCraft repair) {
        int costFull = Config.getGarageRepairInstantCostFull();
        int fullSeconds = Math.max(1, Config.getGarageRepairSecondsPerFullHealth());
        long remaining = Math.max(0L, repair.finishTick() - server.overworld().getGameTime());
        double ratio = Math.min(1.0, remaining / (fullSeconds * 20.0));
        return Math.max(1, (int) Math.ceil(costFull * ratio));
    }

    /** Человекочитаемая длительность: "1ч 5м", "5м 30с", "45с". */
    private static String formatDuration(int seconds) {
        if (seconds >= 3600) {
            int minutes = (seconds % 3600) / 60;
            return (seconds / 3600) + "ч" + (minutes > 0 ? " " + minutes + "м" : "");
        }
        if (seconds >= 60) {
            int rest = seconds % 60;
            return (seconds / 60) + "м" + (rest > 0 ? " " + rest + "с" : "");
        }
        return seconds + "с";
    }

    // ---------------------------------------------------------------- спавн

    /** Радиус вокруг точки спавна, в котором наличие техники делает точку занятой. */
    private static final double SPAWN_OCCUPANCY_RADIUS = 2.5D;

    public static void handleSpawn(ServerPlayer player, UUID instanceId) {
        if (!GaragePermissions.can(player, GaragePermissions.SPAWN)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_permission_spawn"));
            return;
        }
        if (garageActionDenied(player)) {
            return;
        }
        GarageSavedData data = GarageSavedData.get(player.server);
        StoredVehicle stored = find(data.garageOf(garageKey(player)), instanceId);
        if (stored == null) {
            resync(player);
            return;
        }
        VehicleDefinition def = definitionFor(stored);
        if (!canUseVehicle(player, def)) {
            return;
        }
        ResourceLocation typeId = def != null ? def.entityTypeId() : ResourceLocation.tryParse(stored.defId());
        if (typeId == null || resolveType(typeId) == null) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.entity_missing",
                    def == null ? stored.defId() : def.entityTypeString()));
            return;
        }
        // Из наземного терминала не выезжает авиация (и наоборот) — как и при сдаче техники.
        GarageType vehicleType = vehicleGarageType(def, typeId);
        if (vehicleType != openTypeOf(player)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.wrong_garage_type",
                    Component.translatable(vehicleType.translationKey())));
            return;
        }
        // Лимит флота — до показа меню, иначе игрок выбирает точку и только потом узнаёт об отказе.
        if (!ru.liko.pjmbasemod.common.fleet.VehicleFleetManager.canSpawn(player, vehicleType, typeId)) {
            resync(player);
            return;
        }

        SPAWN_CHOICES.remove(player.getUUID());
        Session session = SESSIONS.getOrDefault(player.getUUID(), fallbackSession(player));
        List<GarageSpawnPoint> points = session.settings().resolvedSpawnPoints();
        if (points.size() <= 1) {
            performSpawn(player, session, instanceId, points.get(0));
            return;
        }

        // Несколько точек — открыть на клиенте меню выбора с пометкой занятости.
        ServerLevel level = session.level();
        List<SpawnPointOptionsPacket.PointOption> options = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            GarageSpawnPoint point = points.get(i);
            boolean free = isSpawnPointFree(level, point);
            String label = "Точка " + (i + 1) + " (" + formatPos(point.pos()) + ")";
            options.add(new SpawnPointOptionsPacket.PointOption(i, label, free));
        }
        SPAWN_CHOICES.put(player.getUUID(), new SpawnChoice(session, instanceId, points));
        PjmNetworking.sendToPlayer(player, new SpawnPointOptionsPacket(instanceId, List.copyOf(options)));
    }

    /**
     * Выбор точки спавна из меню. Индекс применяется к списку, для которого меню и строилось:
     * иначе смена сессии между отправкой меню и кликом уводила технику на точку чужого терминала.
     */
    public static void handleSpawnAtPoint(ServerPlayer player, UUID instanceId, int index) {
        if (!GaragePermissions.can(player, GaragePermissions.SPAWN)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_permission_spawn"));
            return;
        }
        if (garageActionDenied(player)) {
            return;
        }
        SpawnChoice choice = SPAWN_CHOICES.remove(player.getUUID());
        if (choice == null || !choice.instanceId().equals(instanceId)
                || index < 0 || index >= choice.points().size()
                || !sameTerminal(choice.session(), SESSIONS.get(player.getUUID()))) {
            resync(player);
            return;
        }
        performSpawn(player, choice.session(), instanceId, choice.points().get(index));
    }

    /** true — обе сессии указывают на один и тот же терминал. */
    private static boolean sameTerminal(Session choice, @Nullable Session current) {
        return current != null && choice.settings().terminalId().equals(current.settings().terminalId());
    }

    /** Непосредственно спавнит технику на точке с проверкой занятости. Не списывает технику, если точка занята. */
    private static void performSpawn(ServerPlayer player, Session session, UUID instanceId, GarageSpawnPoint point) {
        GarageSavedData data = GarageSavedData.get(player.server);
        StoredVehicle stored = find(data.garageOf(garageKey(player)), instanceId);
        if (stored == null) {
            resync(player);
            return;
        }
        VehicleDefinition def = definitionFor(stored);
        if (!canUseVehicle(player, def)) {
            return;
        }
        ResourceLocation typeId = def != null ? def.entityTypeId() : ResourceLocation.tryParse(stored.defId());
        EntityType<?> type = typeId == null ? null : resolveType(typeId);
        if (type == null) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.entity_missing",
                    def == null ? stored.defId() : def.entityTypeString()));
            return;
        }
        String displayName = displayNameForStored(stored, def);

        ServerLevel level = session.level();

        if (!isSpawnPointFree(level, point)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.spawn_point_occupied"));
            resync(player);
            return;
        }

        // Проверка лимита флота: до списания техники со склада, чтобы при отказе не снимать экземпляр
        GarageType fleetType = vehicleGarageType(def, typeId);
        if (!ru.liko.pjmbasemod.common.fleet.VehicleFleetManager.canSpawn(player, fleetType, typeId)) {
            resync(player);
            return;
        }

        Entity entity = type.create(level);
        if (entity == null) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.entity_missing", typeId.toString()));
            return;
        }

        CompoundTag tag = stored.entityNbt().copy();
        tag.remove("UUID");
        entity.load(tag);
        entity.setUUID(UUID.randomUUID());

        BlockPos spawn = point.pos();
        double x = spawn.getX() + 0.5D;
        double y = spawn.getY();
        double z = spawn.getZ() + 0.5D;
        float yaw = point.yaw();
        entity.moveTo(x, y, z, yaw, 0F);
        entity.setYHeadRot(yaw);
        entity.setYBodyRot(yaw);
        level.addFreshEntity(entity);
        // Регистрируем единицу в учёте флота
        ru.liko.pjmbasemod.common.fleet.VehicleFleetManager.register(entity, player, stored.defId(), fleetType);

        data.remove(garageKey(player), instanceId);
        player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.spawned", displayName));
        ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                ru.liko.pjmbasemod.common.logging.LogCategory.GARAGE,
                player.getGameProfile().getName() + " выгнал из гаража " + displayName
                        + " @ " + spawn.getX() + "," + spawn.getY() + "," + spawn.getZ());
        playGarageSound(level, entity.position(), SoundEvents.PISTON_EXTEND, 0.9F, 0.85F);
        playGarageSound(level, entity.position(), SoundEvents.DISPENSER_LAUNCH, 0.65F, 0.75F);
        TutorialManager.complete(player, TutorialStep.GARAGE);
        resync(player);
    }

    /**
     * true — точка свободна: не замурована блоками и на ней нет техники/сущностей
     * (игроки, ноутбуки и мелочь вроде предметов и опыта не считаются).
     */
    private static boolean isSpawnPointFree(ServerLevel level, GarageSpawnPoint point) {
        // Замурованная точка — не свободна, иначе техника выезжает внутрь стены.
        if (isBlocked(level, point.pos()) || isBlocked(level, point.pos().above())) {
            return false;
        }
        Vec3 center = Vec3.atCenterOf(point.pos());
        AABB box = AABB.ofSize(center, SPAWN_OCCUPANCY_RADIUS * 2.0D,
                SPAWN_OCCUPANCY_RADIUS * 2.0D, SPAWN_OCCUPANCY_RADIUS * 2.0D);
        for (Entity entity : level.getEntities((Entity) null, box, c -> !c.isRemoved())) {
            if (entity instanceof ServerPlayer || entity instanceof NotebookEntity) continue;
            if (entity instanceof net.minecraft.world.entity.item.ItemEntity
                    || entity instanceof net.minecraft.world.entity.ExperienceOrb) continue;
            if (entity.getBoundingBox().distanceToSqr(center) > SPAWN_OCCUPANCY_RADIUS * SPAWN_OCCUPANCY_RADIUS) continue;
            return false;
        }
        return true;
    }

    /** true — в блоке есть коллизия (стена/пол), техника в него не влезет. */
    private static boolean isBlocked(ServerLevel level, BlockPos pos) {
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    /** Кнопка «Убрать»: собирает подходящую технику и открывает на клиенте меню выбора. */
    public static void handleStore(ServerPlayer player) {
        if (!GaragePermissions.can(player, GaragePermissions.STORE)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_permission_store"));
            return;
        }

        List<StoredTarget> targets = collectStorableTargets(player);
        if (targets.isEmpty()) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_vehicle_to_store"));
            return;
        }

        List<StoreOptionsPacket.Option> options = new ArrayList<>();
        for (StoredTarget target : targets) {
            String name = displayNameForEntity(target.entity(), target.def(), target.typeId());
            String entityType = target.typeId() == null ? "" : target.typeId().toString();
            options.add(new StoreOptionsPacket.Option(target.entity().getUUID(), name, entityType));
        }
        PjmNetworking.sendToPlayer(player, new StoreOptionsPacket(List.copyOf(options)));
    }

    /** Выбор конкретной техники из меню: убирает именно её в гараж. */
    public static void handleStoreSelected(ServerPlayer player, UUID entityId) {
        if (!GaragePermissions.can(player, GaragePermissions.STORE)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_permission_store"));
            return;
        }

        StoredTarget chosen = null;
        for (StoredTarget target : collectStorableTargets(player)) {
            if (target.entity().getUUID().equals(entityId)) {
                chosen = target;
                break;
            }
        }
        if (chosen == null) {
            // Техника уехала/исчезла, пока было открыто меню.
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_vehicle_to_store"));
            return;
        }
        if (!canUseVehicle(player, chosen.def())) {
            return;
        }
        if (chosen.session() != null) {
            // Отказ — до подмены сессии, иначе она остаётся на чужом гараже и блокирует игроку его собственный.
            if (deniedFor(player, chosen.session())) {
                return;
            }
            SESSIONS.put(player.getUUID(), chosen.session());
        }
        if (garageAccessDenied(player)) {
            return;
        }
        storeResolvedVehicle(player, chosen.entity(), chosen.def(), chosen.typeId());
    }

    /** Вся техника, доступная для возврата из текущего гаража игрока (отфильтрованная по типу гаража). */
    private static List<StoredTarget> collectStorableTargets(ServerPlayer player) {
        GarageType openType = openTypeOf(player);
        java.util.LinkedHashMap<UUID, StoredTarget> byEntity = new java.util.LinkedHashMap<>();

        Session session = activeStoreSession(player);
        if (session != null) {
            GarageTerminalSettings settings = session.settings();
            Vec3 center = Vec3.atCenterOf(settings.resolvedStoragePos());
            double radius = settings.storageRadius();
            AABB box = AABB.ofSize(center, radius * 2.0D, radius * 2.0D, radius * 2.0D);
            for (Entity entity : session.level().getEntities((Entity) null, box, c -> !c.isRemoved())) {
                ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
                VehicleDefinition def = storableDefinition(typeId);
                if (!canStoreType(typeId, entity, def)) continue;
                if (entity.getBoundingBox().distanceToSqr(center) > radius * radius) continue;
                byEntity.putIfAbsent(entity.getUUID(), new StoredTarget(entity, def, typeId, session));
            }
        }

        AABB near = player.getBoundingBox().inflate(PLAYER_STORE_SEARCH_RADIUS);
        Session playerStorageSession = findStorageSessionAtPlayer(player);
        for (Entity entity : player.serverLevel().getEntities((Entity) null, near, c -> !c.isRemoved())) {
            if (byEntity.containsKey(entity.getUUID())) continue;
            ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            VehicleDefinition def = storableDefinition(typeId);
            if (!canStoreType(typeId, entity, def)) continue;
            Session storageSession = findStorageSession(player, entity);
            if (storageSession == null && playerStorageSession != null && isSuperbWarfareType(typeId)) {
                storageSession = playerStorageSession;
            }
            if (storageSession == null) continue;
            byEntity.put(entity.getUUID(), new StoredTarget(entity, def, typeId, storageSession));
        }

        List<StoredTarget> result = new ArrayList<>();
        for (StoredTarget target : byEntity.values()) {
            if (vehicleGarageType(target.def(), target.typeId()) == openType) {
                result.add(target);
            }
        }
        return result;
    }

    public static void handleRecycle(ServerPlayer player, UUID instanceId) {
        if (!GaragePermissions.can(player, GaragePermissions.STORE)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.no_permission_store"));
            return;
        }
        if (garageActionDenied(player)) {
            return;
        }

        GarageSavedData data = GarageSavedData.get(player.server);
        StoredVehicle stored = find(data.garageOf(garageKey(player)), instanceId);
        if (stored == null) {
            resync(player);
            return;
        }

        VehicleDefinition def = definitionFor(stored);
        if (!canUseVehicle(player, def)) {
            return;
        }
        String displayName = displayNameForStored(stored, def);
        StoredVehicle removed = data.remove(garageKey(player), instanceId);
        if (removed == null) {
            resync(player);
            return;
        }

        playGarageSound(player, SoundEvents.GRINDSTONE_USE, 0.75F, 0.85F);
        // Распил безвозвратен и бьёт по общему пулу — объявляем фракции и пишем в лог, а не молча.
        notifyGarageAudience(player.server, garageKey(player), player.getUUID(),
                Component.translatable("gui.pjmbasemod.garage.recycled_notice", displayName,
                        player.getGameProfile().getName()));
        ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                ru.liko.pjmbasemod.common.logging.LogCategory.GARAGE,
                player.getGameProfile().getName() + " распилил " + displayName);
    }

    // ---------------------------------------------------------------- возврат в гараж

    /**
     * Обрабатывает попытку возврата техники в гараж. true — взаимодействие с техникой нужно поглотить.
     * {@code garageType} — тип гаража, из которого выполняется возврат (определяется ноутбуком в руке).
     */
    public static boolean storeVehicle(ServerPlayer player, Entity entity, GarageType garageType) {
        if (!GaragePermissions.can(player, GaragePermissions.STORE)) {
            return false;
        }
        ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        VehicleDefinition def = findByEntityType(typeId);
        if (def == null && !isSuperbWarfareType(typeId)) {
            return false;
        }
        if (!canUseVehicle(player, def)) {
            return true;
        }
        if (vehicleGarageType(def, typeId) != garageType) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.wrong_garage_type",
                    Component.translatable(vehicleGarageType(def, typeId).translationKey())));
            return true;
        }
        if (!canStoreAtConfiguredPoint(player, entity)) {
            return true;
        }
        if (garageAccessDenied(player)) {
            return true;
        }

        storeResolvedVehicle(player, entity, def, typeId);
        return true;
    }

    /** Тип гаража, к которому относится техника: по определению, иначе авто-классификация по entity id. */
    private static GarageType vehicleGarageType(@Nullable VehicleDefinition def, @Nullable ResourceLocation typeId) {
        return def != null ? def.garageType()
                : ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier.classify(typeId);
    }

    private static void storeResolvedVehicle(ServerPlayer player, Entity entity,
                                             @Nullable VehicleDefinition def, ResourceLocation typeId) {
        // Урон считывается до починки; NBT сохраняется уже целым — очередь ремонта лишь задерживает выдачу.
        float healthRatio = vehicleHealthRatio(entity);
        fullRepairBeforeStore(entity);
        CompoundTag tag = entity.saveWithoutId(new CompoundTag());
        tag.remove("UUID");
        VehicleDefinition resolvedDef = def;
        String displayName = displayNameForEntity(entity, resolvedDef, typeId);
        if (resolvedDef == null && isSuperbWarfareType(typeId)) {
            resolvedDef = VehicleRegistry.get().ensureDefinitionForEntity(typeId, displayName);
            displayName = resolvedDef.displayName();
        }
        String id = resolvedDef == null ? typeId.toString() : resolvedDef.id();

        int repairSecondsFull = Config.getGarageRepairSecondsPerFullHealth();
        if (healthRatio < 0.99F && repairSecondsFull > 0) {
            int seconds = Math.max(5, Math.round((1F - healthRatio) * repairSecondsFull));
            long finishTick = player.server.overworld().getGameTime() + seconds * 20L;
            GarageSavedData.get(player.server).addPending(garageKey(player),
                    GarageSavedData.PendingCraft.repair(UUID.randomUUID(), id, player.getUUID(),
                            finishTick, tag, displayName));
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.repair_started",
                    displayName, formatDuration(seconds)));
        } else {
            GarageSavedData.get(player.server).add(garageKey(player), StoredVehicle.create(id, displayName, tag));
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.stored", displayName));
        }
        playGarageSound(player.serverLevel(), entity.position(), SoundEvents.PISTON_CONTRACT, 0.8F, 0.85F);
        playGarageSound(player.serverLevel(), entity.position(), SoundEvents.IRON_GOLEM_REPAIR, 0.65F, 1.2F);
        // Снимаем запись из учёта флота перед удалением сущности
        ru.liko.pjmbasemod.common.fleet.VehicleFleetManager.unregister(player.server, entity.getUUID());
        entity.discard();
        resync(player);
    }

    /** Доля здоровья техники 0..1; 1 — не повреждена или здоровье не читается. */
    private static float vehicleHealthRatio(Entity entity) {
        if (entity instanceof net.minecraft.world.entity.LivingEntity living) {
            float max = living.getMaxHealth();
            return max <= 0F ? 1F : Math.max(0F, Math.min(1F, living.getHealth() / max));
        }
        if (ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier.isVehicleEntity(entity)) {
            return ru.liko.pjmbasemod.common.compat.SbwRepairCompat.healthRatio(entity);
        }
        return 1F;
    }

    /** Полностью чинит технику перед снятием NBT в гараж (гейт SBW — isVehicleEntity). */
    private static void fullRepairBeforeStore(Entity entity) {
        if (entity instanceof net.minecraft.world.entity.LivingEntity living) {
            living.setHealth(living.getMaxHealth());
        } else if (ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier.isVehicleEntity(entity)) {
            ru.liko.pjmbasemod.common.compat.SbwRepairCompat.fullRepair(entity);
        }
    }

    /**
     * Выдаёт игроку дефолтный экземпляр техники в гараж (для админ-команды).
     * Всегда в пул команды получателя (или личный) — не в случайный именованный гараж
     * по последнему открытому им терминалу, иначе результат команды непредсказуем.
     */
    public static boolean giveDefault(ServerPlayer target, String defId) {
        VehicleDefinition def = VehicleRegistry.get().get(defId);
        if (def == null || def.entityTypeId() == null) return false;
        CompoundTag nbt = buildDefaultNbt(target.serverLevel(), def);
        if (nbt == null) return false;
        GarageSavedData.get(target.server)
                .add(defaultGarageKey(target), StoredVehicle.create(def.id(), def.displayName(), nbt));
        return true;
    }

    // ---------------------------------------------------------------- снимок для GUI

    public static GarageSnapshot buildSnapshot(ServerPlayer player) {
        GarageType type = openTypeOf(player);
        List<GarageSavedData.PendingCraft> pending = GarageSavedData.get(player.server).pendingOf(garageKey(player));
        long now = player.server.overworld().getGameTime();

        // Очки SUPPLY склада фракции для supplyCost; -1 — склад не привязан/не существует.
        int supplyAvailable = -1;
        String warehouseId = warehouseForTeam(Teams.resolvePlayerTeamId(player));
        WarehouseSavedData stock = WarehouseSavedData.get(player.server);
        if (!warehouseId.isBlank() && stock.exists(warehouseId)) {
            supplyAvailable = stock.getPoints(warehouseId, WarehousePoolCategory.SUPPLY);
        }
        boolean admin = GaragePermissions.can(player, GaragePermissions.ADMIN);

        List<GarageSnapshot.DefEntry> defs = new ArrayList<>();
        for (VehicleDefinition def : VehicleRegistry.get().all()) {
            if (def.garageType() != type) continue;
            // Техника, ограниченная по командам, не показывается чужим командам в каталоге.
            if (!teamAllows(player, def)) continue;
            List<GarageSnapshot.CostView> costViews = new ArrayList<>();
            boolean affordable = true;
            for (CostEntry cost : def.cost()) {
                Item item = cost.resolveItem();
                int have = item == null ? 0 : countItem(player.getInventory(), item);
                boolean enough = admin || (item != null && have >= cost.count());
                if (!enough) affordable = false;
                costViews.add(new GarageSnapshot.CostView(cost.item(), cost.count(), enough));
            }
            boolean supplyEnough = admin || def.supplyCost() <= 0 || supplyAvailable >= def.supplyCost();
            if (!supplyEnough) affordable = false;
            String iconItem = def.iconStack().getItem().builtInRegistryHolder().key().location().toString();
            boolean roleAllowed = RoleService.hasAllowedRole(player, def.allowedRoles());
            boolean rankAllowed = RankService.meetsMinRank(player, def.minRank());
            String requiredRankName = RankService.rankDisplayName(def.minRank());
            // Сколько таких машин в сборке и сколько секунд осталось до ближайшей готовой.
            int pendingCount = 0;
            long earliestFinish = Long.MAX_VALUE;
            for (GarageSavedData.PendingCraft craft : pending) {
                if (craft.isRepair() || !craft.defId().equals(def.id())) continue;
                pendingCount++;
                earliestFinish = Math.min(earliestFinish, craft.finishTick());
            }
            int pendingSeconds = pendingCount == 0 ? 0
                    : (int) Math.max(0L, (earliestFinish - now + 19L) / 20L);
            defs.add(new GarageSnapshot.DefEntry(def.id(), def.displayName(), def.entityTypeString(), iconItem,
                    def.category(), def.assemblyTime(), List.copyOf(costViews), affordable,
                    def.supplyCost(), supplyEnough,
                    roleAllowed, def.allowedRoles(), rankAllowed, requiredRankName,
                    pendingCount, pendingSeconds,
                    def.extraNbt() == null ? new CompoundTag() : def.extraNbt().copy()));
        }

        // Очередь сборок и ремонтов гаража — видна всей фракции на всех вкладках.
        List<GarageSnapshot.QueueEntry> queue = new ArrayList<>();
        for (GarageSavedData.PendingCraft craft : pending) {
            String name;
            if (craft.isRepair()) {
                name = craft.storedName();
            } else {
                VehicleDefinition craftDef = VehicleRegistry.get().get(craft.defId());
                name = craftDef == null ? craft.defId() : craftDef.displayName();
            }
            int remainingSeconds = (int) Math.max(0L, (craft.finishTick() - now + 19L) / 20L);
            int instantCost = craft.isRepair() && Config.getGarageRepairInstantCostFull() > 0
                    ? instantRepairCost(player.server, craft) : 0;
            queue.add(new GarageSnapshot.QueueEntry(craft.id(), craft.isRepair(), name,
                    requesterName(player.server, craft.requester()), remainingSeconds, instantCost));
        }

        Session session = SESSIONS.get(player.getUUID());
        String bound = session == null ? "" : session.settings().garageId();
        String garageLabel = !bound.isEmpty() && GarageSavedData.get(player.server).namedExists(bound) ? bound : "";

        List<GarageSnapshot.InstanceEntry> instances = new ArrayList<>();
        for (StoredVehicle stored : GarageSavedData.get(player.server).garageOf(garageKey(player))) {
            VehicleDefinition def = definitionFor(stored);
            ResourceLocation typeId = def != null ? def.entityTypeId() : ResourceLocation.tryParse(stored.defId());
            // Тип гаража: по определению, иначе авто-классификация по entity id (авиация SBW → авиагараж).
            GarageType instType = def != null
                    ? def.garageType()
                    : ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier.classify(typeId);
            if (instType != type) continue;
            String entityType = typeId == null ? "" : typeId.toString();
            boolean roleAllowed = def == null || RoleService.hasAllowedRole(player, def.allowedRoles());
            List<String> allowedRoles = def == null ? List.of() : def.allowedRoles();
            boolean rankAllowed = def == null || RankService.meetsMinRank(player, def.minRank());
            String requiredRankName = def == null ? "" : RankService.rankDisplayName(def.minRank());
            instances.add(new GarageSnapshot.InstanceEntry(stored.instanceId(), stored.defId(),
                    displayNameForStored(stored, def), entityType, stored.entityNbt().copy(),
                    roleAllowed, allowedRoles, rankAllowed, requiredRankName));
        }

        return new GarageSnapshot(List.copyOf(defs), List.copyOf(instances),
                List.copyOf(queue), garageLabel, Config.getGarageAssemblySlots(),
                GaragePermissions.can(player, GaragePermissions.CRAFT),
                GaragePermissions.can(player, GaragePermissions.SPAWN),
                GaragePermissions.can(player, GaragePermissions.STORE));
    }

    // ---------------------------------------------------------------- утилиты

    private static boolean canUseVehicle(ServerPlayer player, @Nullable VehicleDefinition def) {
        if (def == null) {
            return true;
        }
        // OP/ADMIN игнорирует ограничения техники по команде/роли/рангу.
        if (GaragePermissions.can(player, GaragePermissions.ADMIN)) {
            return true;
        }
        if (!teamAllows(player, def)) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.team_restricted"));
            return false;
        }
        if (!RoleService.hasAllowedRole(player, def.allowedRoles())) {
            player.sendSystemMessage(RoleService.requiredRoleMessage(def.allowedRoles()));
            return false;
        }
        if (!RankService.meetsMinRank(player, def.minRank())) {
            player.sendSystemMessage(RankService.requiredRankMessage(def.minRank()));
            return false;
        }
        int minOnline = def.minPlayersOnline();
        // Онлайн — абсолютный по серверу, не по фракции.
        int online = player.server.getPlayerCount();
        if (minOnline > 0 && online < minOnline) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.min_players", minOnline, online));
            return false;
        }
        return true;
    }

    /** Доступна ли техника команде игрока (true, если ограничения по командам нет). */
    private static boolean teamAllows(ServerPlayer player, VehicleDefinition def) {
        if (!def.teamRestricted()) return true;
        String team = Teams.resolvePlayerTeamId(player);
        return team != null && def.allowedTeams().contains(team);
    }

    @Nullable
    private static EntityType<?> resolveType(ResourceLocation id) {
        Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
        return type.orElse(null);
    }

    @Nullable
    private static CompoundTag buildDefaultNbt(ServerLevel level, VehicleDefinition def) {
        EntityType<?> type = def.entityTypeId() == null ? null : resolveType(def.entityTypeId());
        if (type == null) return null;
        Entity temp = type.create(level);
        if (temp == null) return null;
        CompoundTag tag = temp.saveWithoutId(new CompoundTag());
        tag.remove("UUID");
        temp.discard();
        CompoundTag extra = def.extraNbt();
        if (extra != null) tag.merge(extra);
        return tag;
    }

    @Nullable
    private static VehicleDefinition findByEntityType(@Nullable ResourceLocation typeId) {
        return VehicleRegistry.get().findByEntityType(typeId);
    }

    /**
     * Определение для сохранённого экземпляра: по id, иначе по типу сущности.
     * Легаси-записи и SBW-импорт хранят в {@code defId} сырой id сущности — без этого фолбэка
     * такая техника считалась «неизвестной» и обходила ограничения по команде, роли и рангу.
     */
    @Nullable
    private static VehicleDefinition definitionFor(StoredVehicle stored) {
        VehicleDefinition def = VehicleRegistry.get().get(stored.defId());
        return def != null ? def : findByEntityType(ResourceLocation.tryParse(stored.defId()));
    }

    @Nullable
    private static StoredVehicle find(List<StoredVehicle> list, UUID instanceId) {
        for (StoredVehicle vehicle : list) {
            if (vehicle.instanceId().equals(instanceId)) return vehicle;
        }
        return null;
    }

    private static Session fallbackSession(ServerPlayer player) {
        return new Session(player.serverLevel(),
                GarageTerminalSettings.temporary(player.serverLevel().dimension(), player.blockPosition(), player.getYRot()),
                false);
    }

    private static Session sessionFor(NotebookEntity terminal) {
        ServerLevel level = (ServerLevel) terminal.level();
        GarageTerminalSettings settings = GarageTerminalSavedData.get(level.getServer())
                .remember(terminal.getUUID(), level, terminal.blockPosition(), terminal.getYRot());
        return new Session(level, settings, true);
    }

    private static boolean canStoreAtConfiguredPoint(ServerPlayer player, Entity entity) {
        Session session = findStorageSession(player, entity);
        if (session == null) {
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.garage.outside_storage_zone"));
            return false;
        }
        // Отказ — до подмены сессии, иначе она остаётся на чужом гараже и блокирует игроку его собственный.
        if (deniedFor(player, session)) {
            return false;
        }

        SESSIONS.put(player.getUUID(), session);
        return true;
    }

    @Nullable
    private static Session activeStoreSession(ServerPlayer player) {
        Session current = SESSIONS.get(player.getUUID());
        if (current != null && current.terminalBacked()) {
            return current;
        }
        return editableSession(player);
    }

    @Nullable
    private static Session findStorageSession(ServerPlayer player, Entity entity) {
        if (!(entity.level() instanceof ServerLevel level)) {
            return null;
        }

        GarageTerminalSettings storedZone = GarageTerminalSavedData.get(level.getServer()).findStorage(level, entity);
        if (storedZone != null) {
            return new Session(level, storedZone, true);
        }

        NotebookEntity terminal = findNearestTerminal(level, entity, TERMINAL_STORAGE_FALLBACK_RADIUS);
        if (terminal != null) {
            Session terminalSession = sessionFor(terminal);
            if (isInsideStorageZone(entity, terminalSession.settings())) {
                return terminalSession;
            }
        }

        Session current = SESSIONS.get(player.getUUID());
        if (current != null && current.level() == level && isInsideStorageZone(entity, current.settings())) {
            return current;
        }

        return null;
    }

    @Nullable
    private static Session findStorageSessionAtPlayer(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 pos = player.position();
        String dimension = level.dimension().location().toString();
        GarageTerminalSettings best = null;
        double bestDistance = Double.MAX_VALUE;

        for (GarageTerminalSettings settings : GarageTerminalSavedData.get(player.server).all()) {
            if (!dimension.equals(settings.dimension())) continue;
            Vec3 center = Vec3.atCenterOf(settings.resolvedStoragePos());
            double distance = center.distanceToSqr(pos);
            double radius = settings.storageRadius();
            if (distance > radius * radius) continue;
            if (distance < bestDistance) {
                best = settings;
                bestDistance = distance;
            }
        }

        if (best != null) {
            return new Session(level, best, true);
        }

        Session current = SESSIONS.get(player.getUUID());
        if (current != null && current.level() == level && isPointInsideStorageZone(pos, current.settings())) {
            return current;
        }

        return null;
    }

    /**
     * Терминал, настройки которого правят команды {@code /pjm garage ...}.
     *
     * <p>Явно выбранный терминал (открытый GUI ноутбука) главнее близости: точка спавна задаётся
     * позицией игрока, админ отходит от терминала на место выезда — и поиск «ближайшего» молча
     * уводил правку в соседний ноутбук. Ближайший берётся только для первого выбора (сессии ещё нет)
     * и только когда он однозначен; при двух и более терминалах рядом — отказ со списком.</p>
     */
    @Nullable
    private static Session editableSession(ServerPlayer player) {
        Session current = SESSIONS.get(player.getUUID());
        if (current != null && current.terminalBacked() && current.level() == player.serverLevel()) {
            Session fresh = refreshed(current);
            if (fresh != null) {
                return announceTarget(player, fresh);
            }
            // Терминал больше не зарегистрирован (снесён) — сессия мертва, выбираем заново.
            SESSIONS.remove(player.getUUID());
            EDIT_TARGET.remove(player.getUUID());
        }

        List<NotebookEntity> nearby = terminalsAround(player, TERMINAL_COMMAND_RADIUS);
        if (nearby.size() > 1) {
            player.sendSystemMessage(Component.literal("Рядом " + nearby.size()
                    + " терминалов гаража — открой нужный ноутбук, чтобы команда попала именно в него:"));
            for (NotebookEntity terminal : nearby) {
                player.sendSystemMessage(Component.literal(" • " + formatPos(terminal.blockPosition())));
            }
            return null;
        }
        if (nearby.size() == 1) {
            return announceTarget(player, sessionFor(nearby.get(0)));
        }

        return null;
    }

    /** Настройки терминала сессии заново из мира; null — терминал больше не зарегистрирован. */
    @Nullable
    private static Session refreshed(Session session) {
        GarageTerminalSettings fresh = GarageTerminalSavedData.get(session.level().getServer())
                .get(session.settings().terminalId());
        return fresh == null ? null : new Session(session.level(), fresh, true);
    }

    /** При смене цели правки сообщает игроку, какой терминал правится — чтобы правка не уходила молча. */
    private static Session announceTarget(ServerPlayer player, Session session) {
        UUID terminalId = session.settings().terminalId();
        if (!terminalId.equals(EDIT_TARGET.put(player.getUUID(), terminalId))) {
            String garageId = session.settings().garageId();
            player.sendSystemMessage(Component.literal("Правится терминал " + shortId(terminalId)
                    + " @ " + formatPos(session.settings().terminalPos())
                    + (garageId.isEmpty() ? "" : " (гараж '" + garageId + "')")));
        }
        return session;
    }

    /** Терминалы вокруг игрока, ближайший первым. */
    private static List<NotebookEntity> terminalsAround(ServerPlayer player, int radius) {
        List<NotebookEntity> found = new ArrayList<>(player.serverLevel().getEntitiesOfClass(NotebookEntity.class,
                player.getBoundingBox().inflate(radius), terminal -> !terminal.isRemoved()));
        found.sort(Comparator.comparingDouble(terminal -> terminal.position().distanceToSqr(player.position())));
        return found;
    }

    private static boolean isInsideStorageZone(Entity entity, GarageTerminalSettings settings) {
        Vec3 center = Vec3.atCenterOf(settings.resolvedStoragePos());
        double radius = settings.storageRadius();
        return entity.getBoundingBox().distanceToSqr(center) <= radius * radius;
    }

    private static boolean isPointInsideStorageZone(Vec3 pos, GarageTerminalSettings settings) {
        Vec3 center = Vec3.atCenterOf(settings.resolvedStoragePos());
        double radius = settings.storageRadius();
        return center.distanceToSqr(pos) <= radius * radius;
    }

    @Nullable
    private static NotebookEntity findNearestTerminal(ServerLevel level, Entity entity, int radius) {
        AABB searchBox = entity.getBoundingBox().inflate(radius);
        NotebookEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (NotebookEntity terminal : level.getEntitiesOfClass(NotebookEntity.class, searchBox, terminal -> !terminal.isRemoved())) {
            double distance = terminal.position().distanceToSqr(entity.position());
            if (distance < bestDistance) {
                best = terminal;
                bestDistance = distance;
            }
        }
        return best;
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static void playGarageSound(ServerPlayer player, SoundEvent sound, float volume, float pitch) {
        playGarageSound(player.serverLevel(), player.position(), sound, volume, pitch);
    }

    private static void playGarageSound(ServerLevel level, Vec3 pos, SoundEvent sound, float volume, float pitch) {
        level.playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.PLAYERS, volume, pitch);
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }

    private static String displayNameForStored(StoredVehicle stored, @Nullable VehicleDefinition def) {
        if (def != null && !def.displayName().isBlank()) {
            return def.displayName();
        }

        String customName = stored.customName();
        ResourceLocation typeId = ResourceLocation.tryParse(stored.defId());
        if (isUsefulStoredName(customName, typeId)) {
            return customName;
        }

        return typeId == null ? stored.defId() : displayNameForType(typeId);
    }

    private static String displayNameForEntity(Entity entity, @Nullable VehicleDefinition def, ResourceLocation typeId) {
        if (def != null && !def.displayName().isBlank()) {
            return def.displayName();
        }

        String entityName = entity.getName().getString();
        if (isUsefulStoredName(entityName, typeId)) {
            return entityName;
        }

        return displayNameForType(typeId);
    }

    private static boolean isUsefulStoredName(@Nullable String name, @Nullable ResourceLocation typeId) {
        if (name == null || name.isBlank()) return false;
        if (typeId != null && name.equals(typeId.toString())) return false;
        return !name.startsWith("entity.") && !name.contains(":");
    }

    private static String prettyEntityName(ResourceLocation typeId) {
        String[] parts = typeId.getPath().split("[_\\-]+");
        StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (part.isBlank()) continue;
            if (!result.isEmpty()) result.append(' ');
            result.append(prettyNamePart(part));
        }
        return result.isEmpty() ? typeId.toString() : result.toString();
    }

    private static String displayNameForType(ResourceLocation typeId) {
        String key = "entity." + typeId.getNamespace() + "." + typeId.getPath();
        String translated = Language.getInstance().getOrDefault(key);
        if (!translated.equals(key) && !translated.isBlank()) {
            return translated.trim();
        }
        return prettyEntityName(typeId);
    }

    private static String prettyNamePart(String part) {
        if (part.length() <= 2 && part.chars().allMatch(Character::isLetter)) {
            return part.toUpperCase(Locale.ROOT);
        }
        if (part.chars().allMatch(Character::isDigit)) {
            return part;
        }
        return Character.toUpperCase(part.charAt(0)) + part.substring(1);
    }

    @Nullable
    private static VehicleDefinition storableDefinition(@Nullable ResourceLocation typeId) {
        return findByEntityType(typeId);
    }

    private static boolean canStoreType(@Nullable ResourceLocation typeId, Entity entity, @Nullable VehicleDefinition def) {
        if (def != null) return true;
        if (!isSuperbWarfareType(typeId)) return false;
        if (entity instanceof ServerPlayer || entity instanceof NotebookEntity) return false;
        return true;
    }

    private static boolean isSuperbWarfareType(@Nullable ResourceLocation typeId) {
        return typeId != null && SBW_NAMESPACES.contains(typeId.getNamespace());
    }

    @Nullable
    private static Float yawFromDirection(String direction) {
        return switch (normalizedDirection(direction)) {
            case "south" -> 0F;
            case "west" -> 90F;
            case "north" -> 180F;
            case "east" -> 270F;
            default -> null;
        };
    }

    private static String normalizedDirection(String direction) {
        String value = direction == null ? "" : direction.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "n" -> "north";
            case "e" -> "east";
            case "s", "soulth" -> "south";
            case "w" -> "west";
            default -> value;
        };
    }

    /** OP не платит ни очками склада, ни предметами — иначе выходило «бесплатно по очкам, но за железо». */
    private static boolean canAfford(ServerPlayer player, VehicleDefinition def) {
        if (GaragePermissions.can(player, GaragePermissions.ADMIN)) return true;
        Inventory inv = player.getInventory();
        for (CostEntry cost : def.cost()) {
            Item item = cost.resolveItem();
            if (item == null || countItem(inv, item) < cost.count()) return false;
        }
        return true;
    }

    private static void consumeCost(ServerPlayer player, VehicleDefinition def) {
        if (GaragePermissions.can(player, GaragePermissions.ADMIN)) return;
        Inventory inv = player.getInventory();
        for (CostEntry cost : def.cost()) {
            Item item = cost.resolveItem();
            if (item == null) continue;
            removeItems(inv, item, cost.count());
        }
    }

    private static int countItem(Inventory inv, Item item) {
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.is(item)) total += stack.getCount();
        }
        return total;
    }

    private static void removeItems(Inventory inv, Item item, int count) {
        int remaining = count;
        for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !stack.is(item)) continue;
            int take = Math.min(remaining, stack.getCount());
            stack.shrink(take);
            remaining -= take;
        }
        if (remaining > 0) {
            Pjmbasemod.LOGGER.warn("Garage: не удалось списать {}x {} у игрока {}", count, item, inv.player.getName().getString());
        }
    }
}
