package ru.liko.pjmbasemod.common.warehouse;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.common.entity.QuartermasterEntity;
import ru.liko.pjmbasemod.common.faction.BrigService;
import ru.liko.pjmbasemod.common.faction.SupplyApprovalManager;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.inventory.InventoryLimitService;
import ru.liko.pjmbasemod.common.item.SupplyCrateItem;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.OpenWarehousePacket;
import ru.liko.pjmbasemod.common.network.packet.WarehouseSyncPacket;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.access.AccessPermissions;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.tutorial.TutorialHints;
import ru.liko.pjmbasemod.common.tutorial.TutorialManager;
import ru.liko.pjmbasemod.common.tutorial.TutorialStep;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверная логика системы склада: открытие GUI, выдача предметов за очки, приём ящиков.
 */
public final class WarehouseManager {

    /** Активная сессия игрока у конкретного NPC-кладовщика. */
    private record Session(String warehouseId, List<String> allowedCategories, int withdrawLimit, int cooldownTicks) {}

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_WITHDRAW = new ConcurrentHashMap<>();

    private WarehouseManager() {}

    // ---------------------------------------------------------------- открытие GUI

    public static void openWarehouse(ServerPlayer player, QuartermasterEntity npc) {
        if (!hasTeamAccess(player, npc)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.no_access"), true);
            return;
        }
        String warehouseId = npc.getWarehouseId();
        if (warehouseId.isBlank()) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.npc_unbound"), true);
            return;
        }
        SESSIONS.put(player.getUUID(), sessionFor(npc));
        PjmNetworking.sendToPlayer(player, new OpenWarehousePacket(buildSnapshot(player, npc)));
    }

    /**
     * Debug-версия открытия склада: без NPC, все категории, склад "debug",
     * без лимитов и кулдауна. Используется командой {@code /pjm debug open warehouse}.
     */
    public static void openWarehouseDebug(ServerPlayer player) {
        Session session = new Session("debug", List.of(), 0, 0);
        SESSIONS.put(player.getUUID(), session);
        PjmNetworking.sendToPlayer(player, new OpenWarehousePacket(buildSnapshot(player, session)));
    }

    private static void resync(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        PjmNetworking.sendToPlayer(player, new WarehouseSyncPacket(buildSnapshot(player, session)));
    }

    // ---------------------------------------------------------------- выдача

    public static void handleWithdraw(ServerPlayer player, String defId, int count) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        if (!WarehousePermissions.can(player, WarehousePermissions.WITHDRAW)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.no_permission"), true);
            return;
        }
        if (BrigService.isJailed(player)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.brig.blocked"), true);
            return;
        }

        WarehouseItemDefinition def = WarehouseItemRegistry.get().get(defId);
        if (def == null) {
            resync(player);
            return;
        }
        if (!allowsCategory(session, def.displayCategory())) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.category_blocked"), true);
            return;
        }
        if (!teamAllows(player, def)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.team_restricted"), true);
            return;
        }
        if (!RoleService.hasAllowedRole(player, def.allowedRoles())) {
            player.displayClientMessage(RoleService.requiredRoleMessage(def.allowedRoles()), true);
            return;
        }
        if (!RankService.meetsMinRank(player, def.minRank())) {
            player.displayClientMessage(RankService.requiredRankMessage(def.minRank()), true);
            return;
        }
        if (!WarehouseDonorPermissions.canAccess(player, def)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.donate_restricted"), true);
            return;
        }
        if (!accessAllows(player, def)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.access_required"), true);
            return;
        }

        if (def.createStack(1).isEmpty()) {
            resync(player);
            return;
        }

        // Кулдаун
        long now = player.serverLevel().getGameTime();
        if (session.cooldownTicks() > 0) {
            Long last = LAST_WITHDRAW.get(player.getUUID());
            if (last != null && now - last < session.cooldownTicks()) {
                long left = (session.cooldownTicks() - (now - last)) / 20L + 1L;
                player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.cooldown", left), true);
                return;
            }
        }

        // Одна выдача = ровно quantity штук за pointCost очков (фиксированная пачка, без массовой выдачи).
        int amount = def.quantity();
        int cost = def.pointCost();

        // Проверка свободного места в незаблокированных слотах инвентаря (анти-переполнение).
        ItemStack template = def.createStack(1, player.level().registryAccess());
        if (InventoryLimitService.freeSpaceFor(player, template) < amount) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.inventory_full"), true);
            resync(player);
            return;
        }

        // Дорогая позиция — только с санкции командира. Стоит после проверки места в инвентаре,
        // чтобы не гонять командира ради выдачи, которая всё равно не влезет.
        if (SupplyApprovalManager.gate(player, SupplyApprovalManager.Kind.WAREHOUSE_WITHDRAW,
                def.id(), def.displayName(), cost, def.requiresApproval())) {
            resync(player);
            return;
        }

        // Личный лимит (анти-«пылесос»): потолок зависит от ранга игрока (OP — безлимит).
        // Списываем до склада, чтобы при нехватке очков склада вернуть его.
        WarehouseBudgetLimits.Limit limit = WarehouseBudgetLimits.forPlayer(player);
        boolean budgetEnabled = !limit.unlimited();
        WarehousePersonalBudgetSavedData budget = budgetEnabled
                ? WarehousePersonalBudgetSavedData.get(player.server) : null;
        if (budgetEnabled && !budget.trySpend(player.server, player.getUUID(), cost, limit.max(), limit.regenPerHour())) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.budget_exhausted"), true);
            TutorialHints.show(player, TutorialHints.Hint.WAREHOUSE_POINTS);
            resync(player);
            return;
        }

        WarehouseSavedData stock = WarehouseSavedData.get(player.server);
        if (!stock.trySpend(session.warehouseId(), def.pool(), cost)) {
            if (budgetEnabled) budget.refund(player.server, player.getUUID(), cost, limit.max(), limit.regenPerHour()); // откат
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.not_enough_points"), true);
            TutorialHints.show(player, TutorialHints.Hint.WAREHOUSE_POINTS);
            resync(player);
            return;
        }

        giveItem(player, def, amount);
        LAST_WITHDRAW.put(player.getUUID(), now);
        ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                ru.liko.pjmbasemod.common.logging.LogCategory.WAREHOUSE,
                player.getGameProfile().getName() + " взял со склада " + def.displayName()
                        + " ×" + amount + " (-" + cost + " очк.)");
        player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.withdrawn",
                amount, def.displayName()), true);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP,
                SoundSource.PLAYERS, 0.6F, 1.0F);
        TutorialManager.complete(player, TutorialStep.WAREHOUSE);
        resync(player);
    }

    // ---------------------------------------------------------------- сдача предметов

    /**
     * Сдаёт на склад до {@code count} предметов по id определения и возвращает игроку очки в пул.
     * Для предметов с прочностью начисление масштабируется по остатку прочности
     * (изношенный предмет даёт меньше очков), многоразовые (без прочности) — полную ставку.
     */
    public static void handleDeposit(ServerPlayer player, String defId, int count) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;

        WarehouseItemDefinition def = WarehouseItemRegistry.get().get(defId);
        if (def == null) {
            resync(player);
            return;
        }
        if (!def.depositable()) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.not_depositable"), true);
            return;
        }
        if (!allowsCategory(session, def.displayCategory())) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.category_blocked"), true);
            return;
        }
        // Запись другой фракции скрыта в GUI, но пакет можно отправить вручную.
        if (!teamAllows(player, def)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.team_restricted"), true);
            return;
        }
        if (def.createStack(1).isEmpty()) {
            resync(player);
            return;
        }

        // count — число ПАЧЕК (симметрично выдаче, где один клик = одна пачка), а не штук.
        // Иначе одиночный клик (count=1) при quantity>1, например у патронов, давал бы 1/quantity = 0 пачек.
        int wantBatches = Math.max(1, count);
        int quantity = Math.max(1, def.quantity());

        // Сколько годных к сдаче штук есть в инвентаре (убитые «в ноль» не считаем — они дают 0 очков).
        int available = 0;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (def.matchesStack(stack, player.registryAccess()) && durabilityFactor(stack) > 0.0) {
                available += stack.getCount();
            }
        }

        // Сдаём ТОЛЬКО целыми пачками по quantity штук (симметрично выдаче). Это закрывает дюп:
        // нельзя получить quantity штук за pointCost, а затем вернуть по одной за полный refund.
        int availableBatches = available / quantity;
        int batches = Math.min(wantBatches, availableBatches);
        if (batches <= 0) {
            player.displayClientMessage(quantity > 1
                    ? Component.translatable("gui.pjmbasemod.warehouse.deposit_need_batch", quantity)
                    : Component.translatable("gui.pjmbasemod.warehouse.nothing_to_deposit"), true);
            return;
        }
        int toConsume = batches * quantity;

        int deposited = 0;
        double weightSum = 0.0;     // суммарная доля прочности по списанным штукам (для повреждаемых)
        for (int slot = 0; slot < inventory.getContainerSize() && deposited < toConsume; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!def.matchesStack(stack, player.registryAccess())) continue;
            double factor = durabilityFactor(stack);
            if (factor <= 0.0) continue;        // убитые предметы не списываем за 0 очков
            while (!stack.isEmpty() && deposited < toConsume) {
                weightSum += factor;
                stack.shrink(1);
                deposited++;
            }
        }

        // Возврат ограничен самой дешёвой ценой покупки эквивалентного ItemStack для этой
        // команды. Так разные записи (например, 2 ракеты за 30 и 1 за 35) не дают арбитраж.
        int pointsGained = WarehouseTradePolicy.safeRefund(def.refundValue(), quantity, weightSum,
                equivalentPurchaseOffers(player, def));

        WarehouseSavedData stock = WarehouseSavedData.get(player.server);
        stock.createWarehouse(session.warehouseId());
        stock.addPoints(session.warehouseId(), def.pool(), pointsGained);

        // Сдача восстанавливает и личный лимит (вернул снаряжение — лимит вырос), но не выше потолка ранга.
        WarehouseBudgetLimits.Limit depositLimit = WarehouseBudgetLimits.forPlayer(player);
        if (!depositLimit.unlimited() && pointsGained > 0) {
            WarehousePersonalBudgetSavedData.get(player.server)
                    .refund(player.server, player.getUUID(), pointsGained, depositLimit.max(), depositLimit.regenPerHour());
        }

        ru.liko.pjmbasemod.common.logging.PjmActionLogger.instance().logSubsystem(
                ru.liko.pjmbasemod.common.logging.LogCategory.WAREHOUSE,
                player.getGameProfile().getName() + " сдал на склад " + def.displayName()
                        + " ×" + deposited + " (+" + pointsGained + " очк.)");
        player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.deposited",
                deposited, def.displayName(), pointsGained), true);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP,
                SoundSource.PLAYERS, 0.6F, 0.8F);
        resync(player);
    }

    /** Доля «целости» предмета в диапазоне [0..1]: для повреждаемых — остаток прочности, иначе 1. */
    private static double durabilityFactor(ItemStack stack) {
        if (stack.isEmpty()) return 0.0;
        if (stack.isDamageableItem() && stack.getMaxDamage() > 0) {
            int max = stack.getMaxDamage();
            int remaining = max - stack.getDamageValue();
            return remaining <= 0 ? 0.0 : remaining / (double) max;
        }
        return 1.0;
    }

    /** Сколько таких предметов сейчас в инвентаре игрока. */
    private static int countInInventory(ServerPlayer player, WarehouseItemDefinition def) {
        int total = 0;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (def.matchesStack(stack, player.registryAccess())) total += stack.getCount();
        }
        return total;
    }

    // ---------------------------------------------------------------- приём ящиков

    /** ПКМ ящиком по NPC: сдаёт весь стек в руке на склад, привязанный к NPC. */
    public static void handleCrateInteract(ServerPlayer player, QuartermasterEntity npc, InteractionHand hand) {
        if (!hasTeamAccess(player, npc)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.no_access"), true);
            return;
        }
        String warehouseId = npc.getWarehouseId();
        if (warehouseId.isBlank()) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.npc_unbound"), true);
            return;
        }
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof SupplyCrateItem crate)) return;

        int count = stack.getCount();
        int added = depositCrate(player.server, warehouseId, crate.crateId(), count);
        if (added <= 0) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.crate_unknown"), true);
            return;
        }
        stack.shrink(count);
        notifyDelivery(player.serverLevel(), player, added);
    }

    /**
     * Начисляет очки складу за {@code count} ящиков типа {@code crateId}.
     * @return количество начисленных очков (0 — ящик не настроен).
     */
    public static int depositCrate(net.minecraft.server.MinecraftServer server, String warehouseId,
                                   String crateId, int count) {
        CrateDefinition crate = CrateRegistry.get().get(crateId);
        if (crate == null || count <= 0) return 0;
        int total = crate.points() * count;
        WarehouseSavedData stock = WarehouseSavedData.get(server);
        stock.createWarehouse(warehouseId);
        stock.addPoints(warehouseId, crate.pool(), total);
        return total;
    }

    /** Поглощает брошенные ящики в зонах приёма всех складов. Вызывается из тик-хаба. */
    public static void scanReceptionZones(ServerLevel level) {
        WarehouseSettingsSavedData settings = WarehouseSettingsSavedData.get(level.getServer());
        String dimension = level.dimension().location().toString();
        for (WarehouseSettings s : settings.all()) {
            if (!s.hasReception() || !dimension.equals(s.dimension())) continue;
            net.minecraft.core.BlockPos center = s.receptionPos();
            double r = s.receptionRadius();
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(center).inflate(r);
            List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, box,
                    e -> !e.isRemoved() && e.getItem().getItem() instanceof SupplyCrateItem);
            for (ItemEntity entity : items) {
                ItemStack stack = entity.getItem();
                if (!(stack.getItem() instanceof SupplyCrateItem crate)) continue;
                int count = stack.getCount();
                int added = depositCrate(level.getServer(), s.warehouseId(), crate.crateId(), count);
                if (added <= 0) continue;
                entity.discard();
                level.playSound(null, center, SoundEvents.ITEM_PICKUP,
                        SoundSource.BLOCKS, 0.7F, 1.2F);
                ServerPlayer thrower = entity.getOwner() instanceof ServerPlayer sp ? sp : null;
                if (thrower != null) {
                    notifyDelivery(level, thrower, added);
                }
            }
        }
    }

    // ---------------------------------------------------------------- подсветка зон приёма

    /** Шаг между частицами вдоль ребра куба зоны, в блоках. */
    private static final double EDGE_STEP = 0.5;
    /** Предел частиц на одно ребро — защита от спама на больших радиусах. */
    private static final int MAX_EDGE_STEPS = 48;
    /** Радиус, в котором должен находиться игрок, чтобы зона подсвечивалась. */
    private static final double RENDER_VIEW_DISTANCE = 48.0;

    /**
     * Рисует частицами плоскую рамку зоны приёма каждого склада в этом измерении —
     * квадрат-«след» по полу на уровне точки приёма. Footprint по X/Z совпадает с областью
     * подбора в {@link #scanReceptionZones}, поэтому видно, куда бросать ящики.
     * Вызывается из тик-хаба; отрисовка идёт только если рядом есть игрок.
     */
    public static void renderReceptionZones(ServerLevel level) {
        WarehouseSettingsSavedData settings = WarehouseSettingsSavedData.get(level.getServer());
        String dimension = level.dimension().location().toString();
        for (WarehouseSettings s : settings.all()) {
            if (!s.hasReception() || !dimension.equals(s.dimension())) continue;
            net.minecraft.core.BlockPos center = s.receptionPos();
            double r = s.receptionRadius();
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(center).inflate(r);
            net.minecraft.world.phys.Vec3 mid = box.getCenter();
            if (level.getNearestPlayer(mid.x, mid.y, mid.z, RENDER_VIEW_DISTANCE, false) == null) continue;
            // Пол зоны на уровне блока точки приёма, чуть выше поверхности, чтобы частицы не тонули.
            double floorY = center.getY() + 0.05;
            drawFloorOutline(level, box, floorY);
        }
    }

    /** Рисует частицы вдоль 4 сторон квадрата-следа зоны на заданной высоте. */
    private static void drawFloorOutline(ServerLevel level, net.minecraft.world.phys.AABB box, double y) {
        drawEdge(level, box.minX, y, box.minZ, box.maxX, y, box.minZ);
        drawEdge(level, box.minX, y, box.maxZ, box.maxX, y, box.maxZ);
        drawEdge(level, box.minX, y, box.minZ, box.minX, y, box.maxZ);
        drawEdge(level, box.maxX, y, box.minZ, box.maxX, y, box.maxZ);
    }

    /** Раскладывает частицы по прямой между двумя точками. */
    private static void drawEdge(ServerLevel level, double x1, double y1, double z1,
                                 double x2, double y2, double z2) {
        double dx = x2 - x1, dy = y2 - y1, dz = z2 - z1;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int steps = Math.min(MAX_EDGE_STEPS, Math.max(1, (int) Math.round(length / EDGE_STEP)));
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            level.sendParticles(ParticleTypes.END_ROD,
                    x1 + dx * t, y1 + dy * t, z1 + dz * t,
                    1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    // ---------------------------------------------------------------- снимок для GUI

    public static WarehouseSnapshot buildSnapshot(ServerPlayer player, QuartermasterEntity npc) {
        return buildSnapshot(player, sessionFor(npc));
    }

    private static WarehouseSnapshot buildSnapshot(ServerPlayer player, Session session) {
        WarehouseSavedData stock = WarehouseSavedData.get(player.server);
        EnumMap<WarehousePoolCategory, Integer> points = new EnumMap<>(WarehousePoolCategory.class);
        for (WarehousePoolCategory pool : WarehousePoolCategory.values()) {
            points.put(pool, stock.getPoints(session.warehouseId(), pool));
        }

        List<WarehouseSnapshot.ItemEntry> items = new ArrayList<>();
        for (WarehouseItemDefinition def : WarehouseItemRegistry.get().all()) {
            if (!allowsCategory(session, def.displayCategory())) continue;
            // Предметы, ограниченные по командам, не показываются чужим командам в каталоге.
            if (!teamAllows(player, def)) continue;
            int available = points.getOrDefault(def.pool(), 0);
            boolean affordable = available >= def.pointCost();
            int inInventory = countInInventory(player, def);
            boolean roleAllowed = RoleService.hasAllowedRole(player, def.allowedRoles());
            boolean rankAllowed = RankService.meetsMinRank(player, def.minRank());
            String requiredRankName = RankService.rankDisplayName(def.minRank());
            // Донат-«Доступ» сворачивается в общий флаг доната: GUI гасит предмет так же, как донатный,
            // а точную причину («нужен Доступ») сервер сообщает при попытке выдачи.
            boolean donateAllowed = WarehouseDonorPermissions.canAccess(player, def) && accessAllows(player, def);
            items.add(new WarehouseSnapshot.ItemEntry(def.id(), def.rawDisplayName(), def.iconId(),
                    def.displayCategory(), def.pool(), def.pointCost(), def.maxPerWithdraw(), def.quantity(),
                    safeBatchRefund(player, def), inInventory, available, affordable,
                    roleAllowed, def.allowedRoles(), rankAllowed, requiredRankName, donateAllowed));
        }

        boolean canWithdraw = WarehousePermissions.can(player, WarehousePermissions.WITHDRAW);

        // Личный бюджет (анти-«пылесос») для отображения в меню. Безлимит (OP/ранг) → budgetMax=-1 (∞ в GUI).
        int budget = 0;
        int budgetMax = 0;
        int budgetRegen = 0;
        WarehouseBudgetLimits.Limit snapshotLimit = WarehouseBudgetLimits.forPlayer(player);
        if (snapshotLimit.unlimited()) {
            budgetMax = -1;
        } else {
            budgetMax = snapshotLimit.max();
            budgetRegen = snapshotLimit.regenPerHour();
            budget = WarehousePersonalBudgetSavedData.get(player.server)
                    .getBudget(player.server, player.getUUID(), snapshotLimit.max(), snapshotLimit.regenPerHour());
        }

        return new WarehouseSnapshot(session.warehouseId(), points, List.copyOf(items), canWithdraw,
                budget, budgetMax, budgetRegen);
    }

    // ---------------------------------------------------------------- утилиты

    private static Session sessionFor(QuartermasterEntity npc) {
        return new Session(npc.getWarehouseId(), npc.getAllowedCategories(),
                npc.getWithdrawLimit(), npc.getCooldownTicks());
    }

    private static boolean allowsCategory(Session session, String displayCategory) {
        return session.allowedCategories().isEmpty()
                || session.allowedCategories().contains(displayCategory.toLowerCase(java.util.Locale.ROOT));
    }

    private static boolean hasTeamAccess(ServerPlayer player, QuartermasterEntity npc) {
        String restriction = npc.getTeamRestriction();
        if (restriction == null || restriction.isBlank()) return true;
        String playerTeam = Teams.resolvePlayerTeamId(player);
        return restriction.equalsIgnoreCase(playerTeam);
    }

    /** Доступен ли предмет команде игрока (true, если ограничения по командам нет). */
    private static boolean teamAllows(ServerPlayer player, WarehouseItemDefinition def) {
        if (!def.teamRestricted()) return true;
        String team = Teams.resolvePlayerTeamId(player);
        return team != null && def.allowedTeams().contains(team);
    }

    /** Есть ли у игрока донат-«Доступ» на предмет (true, если ограничения по Доступу нет). */
    private static boolean accessAllows(ServerPlayer player, WarehouseItemDefinition def) {
        if (!def.accessRestricted()) return true;
        return AccessPermissions.has(player, def.access());
    }

    /** Фактический возврат за целую пачку, который показывается игроку в GUI. */
    private static int safeBatchRefund(ServerPlayer player, WarehouseItemDefinition def) {
        return WarehouseTradePolicy.safeRefund(def.refundValue(), def.quantity(), def.quantity(),
                equivalentPurchaseOffers(player, def));
    }

    /**
     * Цены всех записей, чью выдачу фактически примет выбранная запись сдачи.
     * Пул не фильтруется, потому что личная квота общая для SUPPLY и RAW.
     * Роль, ранг и донат не фильтруются: игроки одной команды могут передать предмет друг другу.
     */
    private static List<WarehouseTradePolicy.PurchaseOffer> equivalentPurchaseOffers(
            ServerPlayer player, WarehouseItemDefinition depositDef) {
        var lookup = player.registryAccess();
        ItemStack depositTemplate = depositDef.createStack(1, lookup);
        List<WarehouseTradePolicy.PurchaseOffer> offers = new ArrayList<>();

        // Собственная цена всегда ограничивает refundValue, даже если шаблон предмета не создался.
        offers.add(new WarehouseTradePolicy.PurchaseOffer(depositDef.pointCost(), depositDef.quantity()));
        if (depositTemplate.isEmpty()) return offers;

        for (WarehouseItemDefinition candidate : WarehouseItemRegistry.get().all()) {
            if (candidate == depositDef || !teamAllows(player, candidate)) continue;
            ItemStack candidateTemplate = candidate.createStack(1, lookup);
            // Используем ту же проверку, что и handleDeposit: если дешёвый стек можно
            // сдать по этой записи, его цена обязана ограничить возврат.
            if (!candidateTemplate.isEmpty() && depositDef.matchesStack(candidateTemplate, lookup)) {
                offers.add(new WarehouseTradePolicy.PurchaseOffer(candidate.pointCost(), candidate.quantity()));
            }
        }
        return offers;
    }

    private static void giveItem(ServerPlayer player, WarehouseItemDefinition def, int amount) {
        net.minecraft.core.HolderLookup.Provider lookup = player.level().registryAccess();
        int remaining = amount;
        int maxStack = Math.max(1, def.createStack(1, lookup).getMaxStackSize());
        while (remaining > 0) {
            int take = Math.min(maxStack, remaining);
            ItemStack stack = def.createStack(take, lookup);
            if (stack.isEmpty()) return;
            player.getInventory().placeItemBackInInventory(stack);
            remaining -= take;
        }
    }

    private static void notifyDelivery(ServerLevel level, ServerPlayer player, int points) {
        player.displayClientMessage(Component.translatable("gui.pjmbasemod.warehouse.delivery_accepted", points), true);
        level.playSound(null, player.blockPosition(), SoundEvents.SMITHING_TABLE_USE, SoundSource.PLAYERS, 0.5F, 1.4F);
    }
}
