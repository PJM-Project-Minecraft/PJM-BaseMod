package ru.liko.pjmbasemod.common.kit;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.basezone.BaseZoneManager;
import ru.liko.pjmbasemod.common.compat.CuriosCompat;
import ru.liko.pjmbasemod.common.compat.SbwGunCompat;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.death.DeathKeepService;
import ru.liko.pjmbasemod.common.inventory.InventoryLimitRegistry;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KitSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.KitMenuAvailabilityPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenKitPacket;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleLimitRegistry;
import ru.liko.pjmbasemod.common.role.RolePermissions;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.role.RoleService.AssignmentResult;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Выдача кита — единственная точка, через которую снаряжение попадает игроку в руки.
 * Оба пути (респавн и меню на базе) идут сюда, чтобы правила не разъезжались.
 */
public final class KitManager {

    /** Последнее отправленное HUD-состояние: пакет уходит только при изменении. */
    private static final Map<UUID, Boolean> LAST_MENU_AVAILABILITY = new HashMap<>();

    /** Зачем выдаём: управляет сообщением игроку и сохранением Curios при смене роли. */
    public enum Reason {
        RESPAWN(false, false),
        MENU(true, false),
        ROLE_CHANGE(true, true);

        private final boolean menuAction;
        private final boolean preserveCurios;

        Reason(boolean menuAction, boolean preserveCurios) {
            this.menuAction = menuAction;
            this.preserveCurios = preserveCurios;
        }

        boolean menuAction() {
            return menuAction;
        }

        boolean preserveCurios() {
            return preserveCurios;
        }
    }

    /** Id слотов брони в китах → ванильные слоты экипировки. */
    private static final Map<String, EquipmentSlot> ARMOR_SLOTS = Map.of(
            "helmet", EquipmentSlot.HEAD,
            "chest", EquipmentSlot.CHEST,
            "legs", EquipmentSlot.LEGS,
            "boots", EquipmentSlot.FEET);

    /**
     * Порядок слотов снаряжения в снимке: сначала броня сверху вниз, затем остальные по алфавиту.
     * Задаётся здесь, потому что карты кита и лоадаута иммутабельные ({@code Map.copyOf}) и
     * порядок обхода у них не определён — без сортировки карточки на экране тасовались бы
     * между запусками сервера. Публичный, потому что редактор строит из него состав слотов:
     * свой список id брони разъехался бы с {@link #ARMOR_SLOTS}, и админ настраивал бы слот,
     * которого выдача не знает.
     */
    public static final List<String> ARMOR_ORDER = List.of("helmet", "chest", "legs", "boots");

    /**
     * Префикс id слота снаряжения, за которым идёт идентификатор curios-слота. Публичный,
     * потому что тот же разбор нужен экрану игрока для подписи слота — иначе строка протокола
     * жила бы в двух местах и молча разъехалась бы.
     */
    public static final String CURIO_PREFIX = "curio:";

    /** Выбираемый предмет, специфичный для роли: ПТУР, ПЗРК, БПЛА, РЭБ-комплекс и т.п. */
    public static final String CLASS_ITEM_SLOT = "class_item";

    /** Выбираемая граната: осколочная, дымовая, светошумовая. Выдаётся в инвентарь. */
    public static final String GRENADE_SLOT = "grenade";

    /** Выбираемый медицинский предмет: аптечка, бинты, стимулятор и т.п. Выдаётся в инвентарь. */
    public static final String MEDICAL_SLOT = "medical";

    private KitManager() {}

    /**
     * Ванильный слот брони по id слота кита; {@code null} — это curios либо неизвестный слот.
     * Публичный, потому что экран снаряжения по нему надевает выбранное на куклу-предпросмотр:
     * своя копия соответствия «helmet → HEAD» разъехалась бы с {@link #ARMOR_SLOTS}, и в меню
     * броня показывалась бы не в том слоте, в который её выдаёт сервер.
     */
    @Nullable
    public static EquipmentSlot armorSlot(String slotId) {
        return ARMOR_SLOTS.get(slotId);
    }

    // ---------------------------------------------------------------- доступ

    /** Проверки доступа этого игрока для {@link LoadoutValidator}. */
    public static KitAccess accessFor(ServerPlayer player) {
        String team = Teams.resolvePlayerTeamId(player);
        return new KitAccess() {
            @Override public boolean rankOk(String minRank) {
                return RankService.meetsMinRank(player, minRank);
            }
            @Override public boolean teamOk(KitWeapon weapon) {
                return weapon.allowsTeam(team);
            }
            @Override public boolean teamOk(KitGearItem gear) {
                return gear.allowsTeam(team);
            }
            @Override public boolean permissionOk(String permission) {
                return KitDonorPermissions.canAccess(player, permission);
            }
            @Override public boolean attachmentFits(String gunId, String attachmentId) {
                return TaczCompat.attachmentFits(gunId, attachmentId);
            }
        };
    }

    /** Актуальный лоадаут игрока: сохранённый, приведённый к текущему киту и правам. */
    public static Loadout currentLoadout(ServerPlayer player) {
        return loadoutFor(player, RoleService.currentRole(player));
    }

    /** Лоадаут игрока для конкретной роли — нужен предпросмотру чужой роли на экране. */
    private static Loadout loadoutFor(ServerPlayer player, @Nullable CombatRole role) {
        if (role == null) return Loadout.empty();
        KitDefinition kit = KitRegistry.get().kit(role);
        Loadout saved = KitRegistry.get().loadouts().get(player.getUUID(), role.id());
        return LoadoutValidator.validate(kit, saved, accessFor(player));
    }

    // ---------------------------------------------------------------- гейты меню

    /** Можно ли открыть меню кита прямо сейчас. */
    public static boolean canOpenMenu(ServerPlayer player) {
        return menuDenialReason(player) == null;
    }

    /** Синхронизирует тот же серверный гейт, который проверяет запрос открытия. */
    public static void syncMenuAvailability(ServerPlayer player) {
        if (player == null || player.tickCount % 5 != 0) return;
        boolean available = canOpenMenu(player);
        Boolean previous = LAST_MENU_AVAILABILITY.put(player.getUUID(), available);
        if (previous == null || previous != available) {
            PjmNetworking.sendToPlayer(player, new KitMenuAvailabilityPacket(available));
        }
    }

    public static void onPlayerLogout(UUID playerId) {
        LAST_MENU_AVAILABILITY.remove(playerId);
    }

    /** Причина отказа в открытии меню; {@code null} — можно открывать. */
    @Nullable
    public static Component menuDenialReason(ServerPlayer player) {
        Component denial = contentDenialReason(player);
        if (denial != null) return denial;
        if (!BaseZoneManager.isInsideOwnZone(player)) {
            return Component.translatable("gui.pjmbasemod.kit.denied.not_in_base");
        }
        return null;
    }

    /**
     * Гейты, без которых экран нечем наполнить: без TACZ не собрать ни одного ствола,
     * без роли не существует и кита. В отличие от зоны базы это не правило игры, а
     * отсутствие данных — поэтому дебаг-открытие ({@link #debugOpenMenu}) снимает
     * зонное ограничение, но эти проверки обязано пройти.
     */
    @Nullable
    private static Component contentDenialReason(ServerPlayer player) {
        if (player == null) return Component.translatable("gui.pjmbasemod.kit.denied.generic");
        if (!TaczCompat.isLoaded()) return Component.translatable("gui.pjmbasemod.kit.denied.no_tacz");
        if (RoleService.currentRole(player) == null) {
            return Component.translatable("gui.pjmbasemod.kit.denied.no_faction");
        }
        return null;
    }

    /**
     * Принудительное открытие экрана снаряжения для осмотра ({@code /pjm debug open kit}):
     * зона базы не проверяется, чтобы смотреть меню можно было где угодно.
     *
     * @return причина отказа или {@code null}, если экран открыт
     */
    @Nullable
    public static Component debugOpenMenu(ServerPlayer player) {
        Component denial = contentDenialReason(player);
        if (denial != null) return denial;
        PjmNetworking.sendToPlayer(player, new OpenKitPacket(buildSnapshot(player)));
        return null;
    }

    // ---------------------------------------------------------------- выдача

    /**
     * Выдаёт кит: чистит инвентарь (кроме предметов из пула {@code deathKeep}) и раскладывает
     * стволы, магазины и фиксированное снаряжение. Молча ничего не делает, если у игрока нет
     * роли — вне фракции кита не существует.
     *
     * <p>Все ранние выходы стоят <b>до</b> очистки инвентаря: очистка без выдачи — это вайп
     * инвентаря на каждом респавне, и особенно больно при {@code keepInventory=true}.</p>
     */
    public static void issue(ServerPlayer player, Reason reason) {
        if (player == null) return;
        // Без TACZ ни один ствол не соберётся (createGun вернёт EMPTY), а подсистема обязана
        // работать на сервере без мода — значит, ничего не выдаём и ничего не трогаем.
        if (!TaczCompat.isLoaded()) return;
        CombatRole role = RoleService.currentRole(player);
        if (role == null) return;

        KitDefinition kit = KitRegistry.get().kit(role);
        // Ненастроенный кит: свежая установка пишет kits.json из KitConfig.defaults() — все
        // пустых китов. До первой настройки админом выдавать нечего, чистить тоже нечего.
        if (kit.primary().isEmpty() && kit.sidearm().isEmpty() && kit.fixed().isEmpty()
                && kit.gear().isEmpty()) return;

        Loadout loadout = currentLoadout(player);

        clearInventoryKeepingDeathPool(player);

        Inventory inventory = player.getInventory();
        Set<Integer> locked = new HashSet<>(InventoryLimitRegistry.get().config().lockedSlots());

        List<ItemStack> extras = new ArrayList<>();
        placeWeapon(player, inventory, locked, kit, loadout, "primary", 0, extras);
        placeWeapon(player, inventory, locked, kit, loadout, "sidearm", 1, extras);

        for (KitFixedItem item : kit.fixed()) {
            ItemStack stack = resolveItem(item.itemId(), item.count(), item.nbt(),
                    player.registryAccess());
            if (stack.isEmpty()) continue;
            if (equipAsArmor(player, stack)) continue;
            extras.add(stack);
        }

        placeGear(player, kit, loadout, reason, extras);

        int dropped = distribute(player, inventory, locked, extras);
        if (dropped > 0) {
            // Переполнение — не только ошибка конфига: большой пул deathKeep мог сам занять
            // все свободные слоты к моменту перевыдачи. Предмет не теряется — падает под ноги.
            Pjmbasemod.LOGGER.warn("Киты: кит роли '{}' не поместился в инвентарь, {} предмет(ов) уронено под ноги",
                    role.id(), dropped);
            // При выдаче из меню actionbar в этом же тике займёт «Снаряжение выдано» и затрёт
            // это сообщение — уводим предупреждение в обычный чат, чтобы игрок увидел оба факта.
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.kit.overflow"), !reason.menuAction());
        }

        if (reason.menuAction()) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.kit.equipped"), true);
        }
    }

    /** Ставит ствол слота в фиксированный слот хотбара; магазины уходят в общий список. */
    private static void placeWeapon(ServerPlayer player, Inventory inventory, Set<Integer> locked,
                                    KitDefinition kit, Loadout loadout, String slot,
                                    int hotbarSlot, List<ItemStack> extras) {
        KitWeapon weapon = kit.weapon(slot, loadout.weaponId(slot));
        if (weapon == null) return;

        Map<String, String> attachments = loadout.attachments(slot);
        int configuredMagazineSize = TaczCompat.magazineSizeWithAttachments(weapon.gunId(), attachments);
        ItemStack gun = TaczCompat.createGun(player.registryAccess(), weapon.gunId(), configuredMagazineSize,
                weapon.fireMode().isBlank() ? null : weapon.fireMode(), null, attachments, 1);
        if (gun.isEmpty()) return;
        int magazineSize = KitAmmoRules.effectiveMagazineSize(
                configuredMagazineSize, TaczCompat.magazineSize(gun));
        TaczCompat.fillMagazine(gun, magazineSize);

        // Слот может быть занят предметом из пула deathKeep (очистка намеренно его не трогает) —
        // в этом случае ствол уходит в extras, как и при заблокированном слоте, а не затирает его.
        if (locked.contains(hotbarSlot) || !inventory.getItem(hotbarSlot).isEmpty()) {
            extras.add(gun);
        } else {
            inventory.setItem(hotbarSlot, gun);
        }

        // Запасные магазины: патрон и его количество берутся у ствола, а не из конфига.
        String ammoId = TaczCompat.ammoId(weapon.gunId());
        if (ammoId.isBlank() || magazineSize <= 0) return;
        ResourceLocation ammo = ResourceLocation.tryParse(ammoId);
        if (ammo == null) return;
        for (int i = 0; i < weapon.magazines(); i++) {
            ItemStack stack = TaczCompat.createStack(ammo, magazineSize);
            if (!stack.isEmpty()) extras.add(stack);
        }
    }

    /**
     * Надевает выбранное игроком снаряжение: броню — в слоты брони, curios — в свои слоты.
     * Пустой выбор в обычном слоте — законное состояние. Обязательные слоты
     * к этому методу уже приходят с серверным фоллбэком из {@link LoadoutValidator}.
     *
     * <p>Curios-слоты кита освобождаются перед обычной выдачей, потому что {@code clearInventoryKeepingDeathPool}
     * до них не достаёт: {@code Inventory} их не содержит. Без очистки в слоте оставался бы предмет,
     * который кит же надел в прошлый раз, {@code equip} не нашёл бы свободной ячейки, и сменить
     * curio через меню стало бы невозможно — новый экземпляр копился бы в рюкзаке при каждом
     * переодевании. Правило пула {@code deathKeep} сохраняется тем же критерием, что и в инвентаре:
     * уцелевшее по пулу остаётся на месте. Слот, где уже лежит ровно тот предмет, который мы
     * собираемся надеть, не трогается ни очисткой, ни пересборкой — иначе «Экипировать» без
     * единой правки снаряжения выбрасывало бы содержимое надетого рюкзака. При смене роли
     * занятый Curios-слот сохраняется целиком: предмет нового класса не заменяет его и не
     * дублируется в обычный инвентарь. В пустой слот предмет нового класса надевается штатно.</p>
     *
     * <p>Броню чистить не нужно — её слоты входят в {@code Inventory} и уже очищены; занятый
     * слот брони здесь означает уцелевший предмет пула либо броню из {@code fixed}, и такой
     * слот не перезаписывается: предмет уходит в инвентарь вместе с остальным.</p>
     */
    private static void placeGear(ServerPlayer player, KitDefinition kit, Loadout loadout,
                                  Reason reason, List<ItemStack> extras) {
        // Слоты, которых у игрока нет, снимок скрывает (buildGear) — значит карточки в меню нет
        // и снять выбор нечем. Пропускаем их и здесь, иначе сохранённый выбор для исчезнувшего
        // слота каждый респавн падал бы в инвентарь свободным предметом. Без мода Curios список
        // пуст — там правило не применяем, предмет по-прежнему выдаётся в инвентарь.
        Set<String> curioSlots = CuriosCompat.isLoaded()
                ? new HashSet<>(CuriosCompat.slotIds(player)) : Set.of();
        for (String slotId : kit.gear().keySet()) {
            boolean curio = slotId.startsWith(CURIO_PREFIX);
            String curioSlot = curio ? slotId.substring(CURIO_PREFIX.length()) : "";
            if (curio && CuriosCompat.isLoaded() && !curioSlots.contains(curioSlot)) continue;

            List<KitGearItem> selectedItems = selectedGearItems(kit, loadout, slotId);
            for (KitGearItem item : selectedItems) {
                ItemStack stack = resolveItem(item.itemId(), 1, item.nbt(), player.registryAccess());

            // SuperbWarfare хранит типы боеприпаса в данных самого оружия. Админ задаёт
            // количество и (необязательно) белый список типов со званием у каждого, поэтому
            // ракета Javelin не сможет случайно получить патроны автомата.
            if (item.ammoCount() > 0 && !stack.isEmpty()) {
                ItemStack ammo = ammoStack(item, stack, loadout.ammoId(slotId));
                if (ammo.isEmpty()) {
                    // Запись без боеприпаса (граната, аптечка): то же поле задаёт размер
                    // выдаваемого стака — иначе гранату можно было бы выдать только одну.
                    stack.setCount(Math.min(item.ammoCount(), stack.getMaxStackSize()));
                } else {
                    addSplitStacks(extras, ammo, effectiveAmmoCount(item, ammo));
                }
            }

            if (curio) {
                // Тот же предмет уже надет — не трогаем слот вовсе. Пересборка выбросила бы NBT:
                // в curio-слоте носят рюкзак, и в нём лежат вещи игрока.
                boolean selectedAlreadyEquipped = !stack.isEmpty()
                        && CuriosCompat.holds(player, curioSlot, stack);
                boolean occupied = CuriosCompat.occupied(player, curioSlot);
                if (KitCurioPolicy.shouldKeepExisting(
                        reason.preserveCurios(), selectedAlreadyEquipped, occupied)) continue;
                CuriosCompat.clear(player, curioSlot, DeathKeepService::isInPool);
            }
            if (stack.isEmpty()) continue;

            EquipmentSlot armor = ARMOR_SLOTS.get(slotId);
            if (armor != null) {
                if (player.getItemBySlot(armor).isEmpty()) {
                    player.setItemSlot(armor, stack);
                } else {
                    extras.add(stack);
                }
            } else if (curio) {
                // Без мода equip() честно вернёт false, и предмет уйдёт в инвентарь.
                if (!CuriosCompat.equip(player, curioSlot, stack)) extras.add(stack);
            } else {
                // Неизвестный слот (задел под гаджеты и гранаты) — предмет всё равно выдаём.
                extras.add(stack);
            }
            }
        }
    }

    /** Один предмет у брони/curios, несколько независимых отметок только у предметов специалиста. */
    private static List<KitGearItem> selectedGearItems(KitDefinition kit, Loadout loadout, String slotId) {
        if (!CLASS_ITEM_SLOT.equals(slotId)) {
            KitGearItem item = kit.gearItem(slotId, loadout.gearId(slotId));
            return item == null ? List.of() : List.of(item);
        }
        List<KitGearItem> result = new ArrayList<>();
        for (String itemId : loadout.specialistItems()) {
            KitGearItem item = kit.gearItem(slotId, itemId);
            if (item != null) result.add(item);
        }
        return result;
    }

    /**
     * Шаблон боеприпаса для выдачи. Без белого списка — тип, выбранный у самого оружия
     * (прежнее поведение). С белым списком берём выбор игрока, но не на слово: искать его
     * приходится среди типов, которые ствол реально принимает, иначе правка {@code loadouts.json}
     * руками выдавала бы произвольный предмет.
     */
    private static ItemStack ammoStack(KitGearItem item, ItemStack gun, String chosenId) {
        if (item.ammo().isEmpty() || chosenId.isBlank()) return SbwGunCompat.ammoForGun(gun);
        for (ItemStack option : SbwGunCompat.ammoOptions(gun)) {
            ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getKey(option.getItem());
            if (id != null && id.toString().equals(chosenId)) return option;
        }
        return SbwGunCompat.ammoForGun(gun);
    }

    /**
     * Пополняет боезапас до количества, которое выдал бы текущий кит. Оружие, броня и прочие
     * предметы не затрагиваются; новые патроны кладутся только в основной инвентарь и никогда
     * не вытесняют имеющиеся предметы.
     *
     * @return сколько единиц боеприпасов добавлено
     */
    public static int refillAmmo(ServerPlayer player) {
        if (player == null) return 0;
        CombatRole role = RoleService.currentRole(player);
        if (role == null) return 0;

        KitDefinition kit = KitRegistry.get().kit(role);
        Loadout loadout = currentLoadout(player);
        List<AmmoQuota> quotas = new ArrayList<>();
        addWeaponAmmoQuota(player, quotas, kit.weapon("primary", loadout.weaponId("primary")),
                loadout.attachments("primary"));
        addWeaponAmmoQuota(player, quotas, kit.weapon("sidearm", loadout.weaponId("sidearm")),
                loadout.attachments("sidearm"));

        for (String slotId : kit.gear().keySet()) {
            KitGearItem item = kit.gearItem(slotId, loadout.gearId(slotId));
            if (item == null || item.ammoCount() <= 0) continue;
            ItemStack gun = resolveItem(item.itemId(), 1, item.nbt(), player.registryAccess());
            ItemStack ammo = ammoStack(item, gun, loadout.ammoId(slotId));
            if (!ammo.isEmpty()) addAmmoQuota(quotas, ammo, effectiveAmmoCount(item, ammo));
        }

        int added = 0;
        for (AmmoQuota quota : quotas) {
            int missing = quota.count() - countAmmo(player.getInventory(), quota.template());
            if (missing > 0) added += addAmmo(player.getInventory(), quota.template(), missing);
        }
        return added;
    }

    private static void addWeaponAmmoQuota(ServerPlayer player, List<AmmoQuota> quotas,
                                           @Nullable KitWeapon weapon, Map<String, String> attachments) {
        if (weapon == null || weapon.magazines() <= 0) return;
        ResourceLocation ammoId = ResourceLocation.tryParse(TaczCompat.ammoId(weapon.gunId()));
        int configuredMagazineSize = TaczCompat.magazineSizeWithAttachments(weapon.gunId(), attachments);
        ItemStack gun = TaczCompat.createGun(player.registryAccess(), weapon.gunId(), 0,
                weapon.fireMode().isBlank() ? null : weapon.fireMode(), false, attachments, 1);
        int magazineSize = KitAmmoRules.effectiveMagazineSize(
                configuredMagazineSize, TaczCompat.magazineSize(gun));
        if (ammoId == null || magazineSize <= 0) return;
        ItemStack ammo = TaczCompat.createStack(ammoId, 1);
        if (!ammo.isEmpty()) addAmmoQuota(quotas, ammo,
                KitAmmoRules.spareRounds(weapon.magazines(), magazineSize));
    }

    private static void addAmmoQuota(List<AmmoQuota> quotas, ItemStack template, int count) {
        if (template == null || template.isEmpty() || count <= 0) return;
        for (int i = 0; i < quotas.size(); i++) {
            AmmoQuota existing = quotas.get(i);
            if (ItemStack.isSameItemSameComponents(existing.template(), template)) {
                quotas.set(i, new AmmoQuota(existing.template(), existing.count() + count));
                return;
            }
        }
        ItemStack copy = template.copy();
        copy.setCount(1);
        quotas.add(new AmmoQuota(copy, count));
    }

    private static int countAmmo(Inventory inventory, ItemStack template) {
        int count = 0;
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (ItemStack.isSameItemSameComponents(stack, template)) count += stack.getCount();
        }
        return count;
    }

    /** Кладёт патроны в основной инвентарь: сперва в неполные стаки, затем в пустые ячейки. */
    private static int addAmmo(Inventory inventory, ItemStack template, int count) {
        int added = 0;
        int firstSlot = KitInventoryPlacement.firstSlot(true);
        for (int slot = firstSlot; slot < inventory.items.size() && count > 0; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!ItemStack.isSameItemSameComponents(stack, template) || stack.getCount() >= stack.getMaxStackSize()) {
                continue;
            }
            int amount = Math.min(count, stack.getMaxStackSize() - stack.getCount());
            stack.grow(amount);
            count -= amount;
            added += amount;
        }
        for (int slot = firstSlot; slot < inventory.items.size() && count > 0; slot++) {
            if (!inventory.getItem(slot).isEmpty()) continue;
            ItemStack stack = template.copy();
            int amount = Math.min(count, stack.getMaxStackSize());
            stack.setCount(amount);
            inventory.setItem(slot, stack);
            count -= amount;
            added += amount;
        }
        return added;
    }

    private record AmmoQuota(ItemStack template, int count) {}

    /**
     * Собирает предмет по registry-id; TACZ-id тоже поддерживается. Публичный, потому что
     * этим же путём экран игрока рисует иконку записи снаряжения: своя копия правила
     * «сначала TACZ, потом ваниль» показывала бы в меню не тот предмет, что выдаст сервер.
     */
    public static ItemStack resolveItem(String itemId, int count) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        if (id == null) return ItemStack.EMPTY;
        ItemStack tacz = TaczCompat.createStack(id, count);
        if (!tacz.isEmpty()) return tacz;
        var vanilla = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        return vanilla == null ? ItemStack.EMPTY : new ItemStack(vanilla, count);
    }

    /**
     * То же плюс сохранённое админом NBT записи. Отдельной перегрузкой, а не полем: id
     * предмета резолвится и там, где записи кита нет вовсе (проверка ввода, иконка патрона).
     */
    public static ItemStack resolveItem(String itemId, int count, String nbt,
                                        @Nullable net.minecraft.core.HolderLookup.Provider registries) {
        ItemStack stack = resolveItem(itemId, count);
        KitItemNbt.apply(stack, nbt, registries);
        return stack;
    }

    /** Надевает броню в её слот. true — предмет пристроен и в инвентарь не идёт. */
    private static boolean equipAsArmor(ServerPlayer player, ItemStack stack) {
        EquipmentSlot slot = player.getEquipmentSlotForItem(stack);
        if (slot == null || !slot.isArmor()) return false;
        if (!player.getItemBySlot(slot).isEmpty()) return false;
        player.setItemSlot(slot, stack);
        return true;
    }

    /**
     * Раскладывает предметы по свободным незаблокированным слотам. Непоместившееся не теряется —
     * падает под ноги игроку (как переполнение в {@code DeathKeepService.restore}), поскольку
     * пул deathKeep мог сам забить все свободные слоты. Возвращает число уроненных предметов.
     */
    private static int distribute(ServerPlayer player, Inventory inventory, Set<Integer> locked, List<ItemStack> stacks) {
        // Боеприпасы раскладываем первыми: обычный предмет может занять любой слот, а патрону
        // разрешён только основной инвентарь. Так при тесном инвентаре граната/аптечка не
        // вытеснит весь боезапас под ноги, оставив свободный hotbar, куда патроны класть нельзя.
        List<ItemStack> ammo = new ArrayList<>();
        List<ItemStack> other = new ArrayList<>();
        for (ItemStack stack : stacks) {
            (isAmmo(stack) ? ammo : other).add(stack);
        }
        return distributeRange(player, inventory, locked, ammo, true)
                + distributeRange(player, inventory, locked, other, false);
    }

    private static int distributeRange(ServerPlayer player, Inventory inventory, Set<Integer> locked,
                                       List<ItemStack> stacks, boolean ammo) {
        int dropped = 0;
        for (ItemStack stack : stacks) {
            boolean placed = false;
            int firstSlot = KitInventoryPlacement.firstSlot(ammo);
            for (int slot = firstSlot; slot < inventory.items.size(); slot++) {
                if (locked.contains(slot)) continue;
                if (!inventory.getItem(slot).isEmpty()) continue;
                inventory.setItem(slot, stack);
                placed = true;
                break;
            }
            if (!placed) {
                player.drop(stack, false);
                dropped++;
            }
        }
        return dropped;
    }

    /** Делит большой боезапас на легальные стаки, сохраняя компоненты шаблона SBW. */
    private static void addSplitStacks(List<ItemStack> target, ItemStack template, int count) {
        if (template == null || template.isEmpty() || count <= 0) return;
        int left = count;
        int maxStack = Math.max(1, template.getMaxStackSize());
        while (left > 0) {
            ItemStack part = template.copy();
            int size = Math.min(left, maxStack);
            part.setCount(size);
            target.add(part);
            left -= size;
        }
    }

    /** Боеприпас поддерживаемых оружейных систем; никогда не получает слот hotbar. */
    private static boolean isAmmo(ItemStack stack) {
        return TaczCompat.isAmmo(stack) || SbwGunCompat.isAmmo(stack);
    }

    /**
     * Боезапас ограничен вместимостью 27 слотов основного инвентаря. Для ракет со stack size 1
     * это не более 27 сущностей даже при ошибке в JSON; обычных патронов помещается больше.
     */
    static int effectiveAmmoCount(KitGearItem item, ItemStack ammo) {
        if (item == null || ammo == null || ammo.isEmpty()) return 0;
        return Math.min(item.ammoCount(), maxAmmoCount(ammo));
    }

    static int maxAmmoCount(ItemStack ammo) {
        if (ammo == null || ammo.isEmpty()) return 0;
        int capacity = KitInventoryPlacement.maxAmmoCount(ammo.getMaxStackSize());
        return Math.min(KitGearItem.MAX_AMMO, capacity);
    }

    /**
     * Чистит инвентарь, сохраняя предметы из пула {@code deathKeep}: полная очистка стёрла бы
     * их и обнулила подсистему сохранения предметов при смерти.
     */
    private static void clearInventoryKeepingDeathPool(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) continue;
            // Правило пула живёт ровно в одном месте — в самой подсистеме смерти. Своя копия
            // сравнения разъезжалась бы на записях без namespace ("bread" против "minecraft:bread")
            // и стирала бы то, что DeathKeepService только что вернул на Clone.
            if (DeathKeepService.isInPool(stack)) continue;
            inventory.setItem(slot, ItemStack.EMPTY);
        }
    }

    // ---------------------------------------------------------------- хук респавна

    /**
     * Автовыдача на любом респавне, включая спавн на рации. Регистрируется в {@code PjmServerEvents}
     * с приоритетом {@code LOWEST}, чтобы отработать после {@code DeploymentService.onRespawn} — он
     * сам подписан на это событие и телепортирует игрока в выбранную точку развёртывания, а кит
     * должен выдаваться уже на месте.
     *
     * <p>Возврат из Энда через портал шлёт то же событие, но это не смерть: инвентарь
     * ванильно сохраняется, и выдача кита стёрла бы его. Отличает только {@code isEndConquered}.</p>
     */
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered()) return;
        if (event.getEntity() instanceof ServerPlayer player) {
            issue(player, Reason.RESPAWN);
        }
    }

    // ---------------------------------------------------------------- снапшот и обработчики

    /** Снимок кита текущей роли игрока: блокировки посчитаны сервером. */
    public static KitSnapshot buildSnapshot(ServerPlayer player) {
        return buildSnapshot(player, null);
    }

    /**
     * Снимок кита. {@code roleOverride} — предпросмотр другой роли: пулы, лоадаут и {@code roleId}
     * берутся у неё, но сама роль игроку <b>не назначается</b> (кулдаун и лимит не тратятся).
     * Их результат виден в {@code locked}/{@code lockReason} списка ролей — там сравнение идёт
     * с реально назначенной ролью, а не с предпросматриваемой.
     */
    public static KitSnapshot buildSnapshot(ServerPlayer player, @Nullable CombatRole roleOverride) {
        CombatRole assigned = RoleService.currentRole(player);
        // Вне фракции роли нет вовсе — предпросматривать нечего.
        if (assigned == null) return KitSnapshot.empty();
        CombatRole role = roleOverride == null ? assigned : roleOverride;
        KitDefinition kit = KitRegistry.get().kit(role);
        KitAccess access = accessFor(player);
        return new KitSnapshot(role.id(), buildRoles(player), loadoutFor(player, role),
                buildPool(kit.primary(), access),
                buildPool(kit.sidearm(), access),
                buildGear(player, kit, access),
                !kit.fixed().isEmpty(),
                KitPermissions.can(player, KitPermissions.ADMIN));
    }

    /** Список ролей с занятостью для экрана: что занято, что закрыто кулдауном. */
    private static List<KitSnapshot.RoleView> buildRoles(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        String team = Teams.resolvePlayerTeamId(player);
        CombatRole currentRole = RoleService.currentRole(player);
        List<KitSnapshot.RoleView> views = new ArrayList<>();
        for (CombatRole role : CombatRole.values()) {
            int limit = RoleLimitRegistry.get().limitFor(team, role);
            // Себя из счётчика не исключаем: игрок видит реальную занятость команды,
            // а не «сколько будет, если я уйду».
            int taken = RoleService.roleCount(server, team, role);

            boolean locked = false;
            String reason = "";
            String requiredRank = RankService.rankDisplayName(RoleLimitRegistry.get().minRankFor(role));
            if (role != currentRole) {
                if (role == CombatRole.SQUAD_LEADER && !SquadManager.isSquadLeader(player)) {
                    locked = true;
                    reason = "gui.pjmbasemod.role.squad_leader_required";
                } else if (!RolePermissions.hasRoleAccess(player, role)) {
                    locked = true;
                    reason = "gui.pjmbasemod.donate.required";
                } else if (!RoleService.meetsRoleRank(player, role)) {
                    locked = true;
                    reason = "gui.pjmbasemod.kit.lock.rank";
                } else {
                    AssignmentResult cap = RoleService.validateRoleCap(server, player.getUUID(), team, role);
                    if (!cap.success()) {
                        locked = true;
                        reason = "gui.pjmbasemod.kit.role.full";
                    }
                }
            }
            views.add(new KitSnapshot.RoleView(role.id(), taken, limit, locked, reason, requiredRank));
        }
        return views;
    }

    private static List<KitSnapshot.WeaponView> buildPool(List<KitWeapon> pool, KitAccess access) {
        List<KitSnapshot.WeaponView> views = new ArrayList<>();
        for (KitWeapon weapon : pool) {
            boolean rank = access.rankOk(weapon.minRank());
            boolean team = access.teamOk(weapon);
            // Чужое по команде оружие не показывается вовсе: звание мотивирует, донат продаёт,
            // а запись другой фракции игроку недоступна в принципе — строка только мозолит глаза.
            if (!team) continue;
            boolean permission = access.permissionOk(weapon.permission());
            String reason = !rank ? "gui.pjmbasemod.kit.lock.rank"
                    : (!permission ? "gui.pjmbasemod.donate.required" : "");
            // Минимальный ранг показывается в списке всегда, а не только после блокировки:
            // игрок заранее видит порог доступности каждого варианта.
            String requiredRank = RankService.rankDisplayName(weapon.minRank());
            Map<String, List<KitSnapshot.AttachmentView>> attachments = new LinkedHashMap<>();
            weapon.attachments().forEach((slot, list) -> {
                // Сортировка по порогу звания: доступные всем сверху, «элитные» внизу.
                List<KitAttachment> sorted = new ArrayList<>(list);
                sorted.sort(Comparator.comparingInt(a -> RankService.rankMinXp(a.minRank())));
                List<KitSnapshot.AttachmentView> views2 = new ArrayList<>();
                for (KitAttachment attachment : sorted) {
                    boolean ok = access.rankOk(attachment.minRank());
                    boolean perm = access.permissionOk(attachment.permission());
                    views2.add(new KitSnapshot.AttachmentView(attachment.id(), attachment.displayName(),
                            !ok || !perm,
                            !ok ? "gui.pjmbasemod.kit.lock.rank"
                                    : (!perm ? "gui.pjmbasemod.donate.required" : ""),
                            RankService.rankDisplayName(attachment.minRank())));
                }
                attachments.put(slot, views2);
            });
            views.add(new KitSnapshot.WeaponView(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.magazines(), !(rank && team && permission), reason, requiredRank, attachments));
        }
        return views;
    }

    /**
     * Пулы снаряжения с блокировками — теми же правилами, что у оружия.
     * Curios-слоты, которых у игрока нет (мод не установлен либо слот не выдан сборкой),
     * в снимок не попадают: предлагать выбор для несуществующего слота бессмысленно.
     */
    private static Map<String, List<KitSnapshot.GearView>> buildGear(ServerPlayer player,
                                                                     KitDefinition kit,
                                                                     KitAccess access) {
        Set<String> curioSlots = new HashSet<>(CuriosCompat.slotIds(player));
        List<String> slots = new ArrayList<>(kit.gear().keySet());
        Comparator<String> armorFirst = Comparator.comparingInt((String slot) -> {
            int index = ARMOR_ORDER.indexOf(slot);
            return index < 0 ? ARMOR_ORDER.size() : index;
        });
        slots.sort(armorFirst.thenComparing(Comparator.naturalOrder()));

        Map<String, List<KitSnapshot.GearView>> result = new LinkedHashMap<>();
        for (String slotId : slots) {
            if (slotId.startsWith(CURIO_PREFIX)
                    && !curioSlots.contains(slotId.substring(CURIO_PREFIX.length()))) {
                continue;
            }
            List<KitSnapshot.GearView> views = new ArrayList<>();
            for (KitGearItem item : kit.gearPool(slotId)) {
                boolean rank = access.rankOk(item.minRank());
                boolean team = access.teamOk(item);
                // Как и у оружия: запись другой фракции скрывается, а не блокируется.
                if (!team) continue;
                boolean permission = access.permissionOk(item.permission());
                String reason = !rank ? "gui.pjmbasemod.kit.lock.rank"
                        : (!permission ? "gui.pjmbasemod.donate.required" : "");
                String requiredRank = RankService.rankDisplayName(item.minRank());
                ItemStack stack = resolveItem(item.itemId(), 1, item.nbt(), player.registryAccess());
                ItemStack ammo = SbwGunCompat.ammoForGun(stack);
                ResourceLocation ammoId = ammo.isEmpty()
                        ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(ammo.getItem());
                List<KitSnapshot.AttachmentView> ammoOptions = new ArrayList<>();
                for (KitAttachment option : item.ammo()) {
                    boolean ok = access.rankOk(option.minRank());
                    boolean perm = access.permissionOk(option.permission());
                    ammoOptions.add(new KitSnapshot.AttachmentView(option.id(), option.displayName(),
                            !ok || !perm,
                            !ok ? "gui.pjmbasemod.kit.lock.rank"
                                    : (!perm ? "gui.pjmbasemod.donate.required" : ""),
                            RankService.rankDisplayName(option.minRank())));
                }
                views.add(new KitSnapshot.GearView(slotId, item.id(), item.itemId(),
                        item.displayName(), item.nbt(), !(rank && team && permission), reason, requiredRank,
                        // Без боеприпаса то же поле — размер выдаваемого стака (см. placeGear).
                        ammo.isEmpty() ? Math.min(item.ammoCount(), stack.getMaxStackSize())
                                : effectiveAmmoCount(item, ammo),
                        ammoId == null ? "" : ammoId.toString(),
                        ammoOptions));
            }
            result.put(slotId, views);
        }
        return result;
    }

    /** Обработчик {@code RequestKitPacket}: гейты и открытие экрана. */
    public static void handleOpenRequest(ServerPlayer player) {
        Component denial = menuDenialReason(player);
        if (denial != null) {
            player.displayClientMessage(denial, true);
            return;
        }
        PjmNetworking.sendToPlayer(player, new OpenKitPacket(buildSnapshot(player)));
    }

    /**
     * Обработчик {@code KitApplyPacket}: применение роли из черновика, ревалидация лоадаута,
     * сохранение, выдача, ответ снапшотом.
     *
     * <p>Роль назначается <b>здесь и только здесь</b> — кулдаун и лимит смены тратятся по
     * «Экипировать», а не при листании классов в меню. При отказе кит не выдаётся и лоадаут
     * не сохраняется: он собран для роли, которую игрок не получил.</p>
     *
     * <p>{@code roleId} обязателен, потому что снимает гонку: между открытием меню и нажатием
     * кнопки роль игрока могла смениться со стороны (командир, вайп), и лоадаут чужого пула
     * затёр бы сохранённый лоадаут новой роли.</p>
     */
    public static void handleApply(ServerPlayer player, String roleId, Loadout requested) {
        // Гейт мог отвалиться между открытием меню и нажатием «Экипировать» (выход
        // из зоны базы, выгрузка TACZ). Экран уже закрыт клиентом — молчание выглядело бы как
        // успешное переодевание, поэтому причину показываем так же, как в handleOpenRequest.
        Component denial = menuDenialReason(player);
        if (denial != null) {
            player.displayClientMessage(denial, true);
            return;
        }
        CombatRole assigned = RoleService.currentRole(player);
        if (assigned == null) return;

        CombatRole target = CombatRole.byIdOrAlias(roleId);
        if (target == null) {
            // Роль из пакета неизвестна: под какой пул собран лоадаут — неизвестно тоже.
            refuseRoleMismatch(player);
            return;
        }
        if (target == CombatRole.SQUAD_LEADER && !SquadManager.isSquadLeader(player)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.role.squad_leader_required"), true);
            PjmNetworking.sendToPlayer(player, new KitSyncPacket(buildSnapshot(player)));
            return;
        }

        if (target != assigned) {
            AssignmentResult result = RoleService.selfAssign(player, target);
            if (!result.success()) {
                player.displayClientMessage(result.message(), true);
                PjmNetworking.sendToPlayer(player, new KitSyncPacket(buildSnapshot(player)));
                return;
            }
        }

        // Авторитет — сохранённая роль, а не результат вызова: сохраняем только под ту роль,
        // которая действительно стоит у игрока после применения.
        CombatRole applied = RoleService.currentRole(player);
        if (applied != target) {
            refuseRoleMismatch(player);
            return;
        }

        KitDefinition kit = KitRegistry.get().kit(applied);
        Loadout valid = LoadoutValidator.validate(kit, requested, accessFor(player));

        KitRegistry.get().loadouts().put(player.getUUID(), player.getGameProfile().getName(), applied.id(), valid);
        if (!KitRegistry.get().loadouts().saveIfDirty()) {
            // Правка жива в памяти и будет дописана следующей удачной записью либо на остановке
            // сервера, но игроку показывается «Снаряжение выдано» — след в логе экономит потом
            // разбор «почему после краша выбор откатился».
            Pjmbasemod.LOGGER.warn("Киты: лоадаут игрока {} (роль {}) не записан на диск —"
                    + " хранится только в памяти", player.getGameProfile().getName(), applied.id());
        }

        boolean roleChanged = target != assigned;
        issue(player, roleChanged ? Reason.ROLE_CHANGE : Reason.MENU);
        if (roleChanged) {
            // assignRoleTo уже показал смену роли в actionbar, но issue() в этом же тике затёр
            // её своим «Снаряжение выдано». Дублируем в чат, чтобы дошли оба факта.
            player.sendSystemMessage(Component.translatable("gui.pjmbasemod.role.assigned_target",
                    Component.translatable(applied.translationKey())));
        }
        PjmNetworking.sendToPlayer(player, new KitSyncPacket(buildSnapshot(player)));
    }

    /** Роль черновика разошлась с реальной: ничего не сохраняем, отдаём свежий снимок. */
    private static void refuseRoleMismatch(ServerPlayer player) {
        player.displayClientMessage(Component.translatable("gui.pjmbasemod.kit.role.mismatch"), true);
        PjmNetworking.sendToPlayer(player, new KitSyncPacket(buildSnapshot(player)));
    }

    /**
     * Обработчик {@code KitSelectRolePacket}: <b>предпросмотр</b> роли. Роль не назначается,
     * кулдаун и лимит не тратятся — уходит снимок с пулами и сохранённым лоадаутом этой роли.
     * Применяет выбор только {@link #handleApply}.
     */
    public static void handlePreviewRole(ServerPlayer player, String roleId) {
        Component denial = menuDenialReason(player);
        if (denial != null) {
            player.displayClientMessage(denial, true);
            return;
        }
        CombatRole role = CombatRole.byIdOrAlias(roleId);
        if (role == null) return;
        if (role == CombatRole.SQUAD_LEADER && !SquadManager.isSquadLeader(player)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.role.squad_leader_required"), true);
            PjmNetworking.sendToPlayer(player, new KitSyncPacket(buildSnapshot(player)));
            return;
        }

        PjmNetworking.sendToPlayer(player, new KitSyncPacket(buildSnapshot(player, role)));
    }
}
