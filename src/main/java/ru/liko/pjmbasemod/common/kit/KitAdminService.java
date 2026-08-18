package ru.liko.pjmbasemod.common.kit;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.compat.CuriosCompat;
import ru.liko.pjmbasemod.common.compat.SbwGunCompat;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket;
import ru.liko.pjmbasemod.common.network.packet.KitAdminSyncPacket;
import ru.liko.pjmbasemod.common.rank.RankDefinition;
import ru.liko.pjmbasemod.common.rank.RankRegistry;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Применение действий редактора китов. Каждое действие правит {@link KitConfig},
 * немедленно пишет файл и отвечает свежим снапшотом.
 */
public final class KitAdminService {

    /** Последняя позиция каждого администратора: переживает закрытие и повторное открытие GUI. */
    private static final Map<UUID, EditorSelection> LAST_SELECTIONS = new LinkedHashMap<>();

    private record EditorSelection(String roleId, String slot, String selectedId) {}

    private KitAdminService() {}

    public static void handle(ServerPlayer player, KitAdminActionPacket packet) {
        if (player == null || packet == null) return;
        if (!KitPermissions.can(player, KitPermissions.ADMIN)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.kit.denied.generic"), true);
            return;
        }

        EditorSelection remembered = LAST_SELECTIONS.get(player.getUUID());
        boolean reopen = packet.action() == KitAdminActionPacket.Action.OPEN;
        String roleId = packet.roleId().isBlank()
                ? (reopen && remembered != null ? remembered.roleId() : CombatRole.DEFAULT.id())
                : packet.roleId();
        String slot = packet.slot().isBlank() && reopen && remembered != null
                ? remembered.slot() : packet.slot();
        // OPEN/SELECT_ROLE/SELECT_WEAPON конфиг не правят и выбор задают явно (у первых двух
        // weaponId пуст — выбор упадёт на последнюю запись пула).
        String selected = switch (packet.action()) {
            case OPEN -> remembered == null ? packet.weaponId() : remembered.selectedId();
            case SELECT_ROLE, SELECT_WEAPON -> packet.weaponId();
            default -> apply(player, packet, roleId);
        };
        KitAdminSnapshot snapshot = buildSnapshot(player, roleId, slot, selected);
        LAST_SELECTIONS.put(player.getUUID(), new EditorSelection(
                snapshot.roleId(), snapshot.slot(), snapshot.selectedId()));
        PjmNetworking.sendToPlayer(player,
                new KitAdminSyncPacket(snapshot));
    }

    /**
     * Слоты снаряжения, которые редактор показывает этому админу: предмет специалиста,
     * граната, медицина, четыре слота брони
     * ({@link KitManager#ARMOR_ORDER} — ровно те, что понимает выдача) плюс curios-слоты
     * самого админа с префиксом {@code curio:}. Порядок стабильный (броня в анатомическом,
     * curios по алфавиту): {@code Map.copyOf} внутри Curios порядка не гарантирует, и без
     * сортировки переключатель слотов тасовался бы между запусками.
     */
    public static List<String> gearSlots(ServerPlayer admin) {
        List<String> slots = new ArrayList<>();
        slots.add(KitManager.CLASS_ITEM_SLOT);
        slots.add(KitManager.GRENADE_SLOT);
        slots.add(KitManager.MEDICAL_SLOT);
        slots.addAll(KitManager.ARMOR_ORDER);
        List<String> curios = new ArrayList<>(CuriosCompat.slotIds(admin));
        curios.sort(Comparator.naturalOrder());
        for (String id : curios) slots.add(KitManager.CURIO_PREFIX + id);
        return slots;
    }

    /**
     * Применяет действие и возвращает id записи, которая должна остаться выбранной.
     *
     * <p>Вид слота разбирается явно. Прежняя развилка «всё, что не {@code sidearm} — это
     * {@code primary}» с появлением слотов снаряжения означала бы, что действие в слоте
     * {@code helmet} правит пул основного оружия, и админ молча испортил бы кит.</p>
     */
    private static String apply(ServerPlayer player, KitAdminActionPacket packet, String roleId) {
        String slot = packet.slot() == null ? "" : packet.slot().trim().toLowerCase(Locale.ROOT);
        if (KitDefinition.isWeaponSlot(slot)) return applyWeapon(player, packet, roleId, slot);
        if (KitAdminSnapshot.FIXED_SLOT.equals(slot)) return applyFixed(player, packet, roleId);
        if (gearSlots(player).contains(slot)) return applyGear(player, packet, roleId, slot);
        player.displayClientMessage(
                Component.translatable("gui.pjmbasemod.kit.admin.unknown_slot", slot), true);
        return packet.selectedId();
    }

    private static String applyWeapon(ServerPlayer player, KitAdminActionPacket packet,
                                      String roleId, String slot) {
        KitConfig config = KitRegistry.get().config();
        Map<String, KitDefinition> kits = new LinkedHashMap<>(config.kits());
        KitDefinition kit = kits.getOrDefault(roleId, KitDefinition.empty(roleId));

        List<KitWeapon> pool = new ArrayList<>(kit.pool(slot));
        int index = indexOf(weaponIds(pool), packet.weaponId());
        // Цель действия (weaponId) и текущий выбор админа (selectedId) — разные записи:
        // кнопки ↑/↓/✕ действуют на свою строку списка, а выбранной остаётся прежняя.
        String selected = packet.selectedId();

        switch (packet.action()) {
            case ADD_WEAPON -> {
                KitWeapon added = new KitWeapon(nextFreeId(weaponIds(pool), "weapon"), defaultGunId(),
                        "", "", "", 2, List.of(), Map.of());
                pool.add(added);
                selected = added.id();
            }
            case REMOVE_WEAPON -> {
                if (index >= 0) {
                    boolean removingSelected = pool.get(index).id().equals(selected);
                    pool.remove(index);
                    // Удалили саму выбранную запись — выбор переезжает на соседнюю (следующую,
                    // а для последней — предыдущую), чтобы взгляд остался на том же месте списка.
                    if (removingSelected) {
                        selected = pool.isEmpty() ? "" : pool.get(Math.min(index, pool.size() - 1)).id();
                    }
                }
            }
            case MOVE_WEAPON -> {
                int target = index + packet.amount();
                if (index >= 0 && target >= 0 && target < pool.size()) {
                    pool.add(target, pool.remove(index));
                }
            }
            case SET_FIELD -> {
                if (index >= 0) {
                    if ("id".equals(packet.field())) {
                        String desired = packet.value().trim().toLowerCase(Locale.ROOT);
                        // Пустой id выбросит KitWeapon.isValid, занятый — dedupe в KitDefinition,
                        // и оба молча. Отказываем заранее, чтобы админ не потерял запись незаметно.
                        if (desired.isBlank()
                                || (!desired.equals(pool.get(index).id())
                                    && indexOf(weaponIds(pool), desired) >= 0)) {
                            player.displayClientMessage(
                                    Component.translatable("gui.pjmbasemod.kit.admin.bad_id"), true);
                            return selected;
                        }
                        // Переименование двигает выбор, только если переименовали выбранную запись.
                        if (selected.equals(pool.get(index).id())) selected = desired;
                    }
                    pool.set(index, withField(pool.get(index), packet.field(), packet.value()));
                }
            }
            case CAPTURE_FROM_HAND -> {
                if (index >= 0) {
                    KitWeapon captured = captureFromHand(player, pool.get(index));
                    if (captured == null) {
                        player.displayClientMessage(
                                Component.translatable("gui.pjmbasemod.kit.admin.no_gun_in_hand"), true);
                        return selected;
                    }
                    pool.set(index, captured);
                }
            }
            case TOGGLE_ATTACHMENT -> {
                if (index >= 0) pool.set(index, toggleAttachment(pool.get(index), packet.field(), packet.value()));
            }
            case SET_ATTACHMENT_RANK -> {
                if (index >= 0) pool.set(index, setAttachmentRank(pool.get(index), packet.field(), packet.value()));
            }
            case SET_ATTACHMENT_PERMISSION -> {
                if (index >= 0) {
                    pool.set(index, setAttachmentPermission(pool.get(index), packet.field(),
                            KitPermission.normalize(packet.value())));
                }
            }
            default -> { return selected; }
        }

        boolean sidearm = "sidearm".equals(slot);
        kits.put(roleId, new KitDefinition(roleId,
                sidearm ? kit.primary() : pool,
                sidearm ? pool : kit.sidearm(),
                kit.gear(),
                kit.fixed()));
        KitRegistry.get().applyAndSave(new KitConfig(config.schemaVersion(), kits));
        return selected;
    }

    /** Обязательные предметы конкретного класса: порядок и количество сохраняются в fixed. */
    private static String applyFixed(ServerPlayer player, KitAdminActionPacket packet, String roleId) {
        KitFixedEditor.Operation operation = switch (packet.action()) {
            case ADD_WEAPON -> KitFixedEditor.Operation.ADD;
            case REMOVE_WEAPON -> KitFixedEditor.Operation.REMOVE;
            case MOVE_WEAPON -> KitFixedEditor.Operation.MOVE;
            case SET_FIELD -> KitFixedEditor.Operation.SET_FIELD;
            case CAPTURE_FROM_HAND -> KitFixedEditor.Operation.CAPTURE;
            default -> null;
        };
        if (operation == null) return packet.selectedId();
        if (operation == KitFixedEditor.Operation.SET_FIELD && "itemId".equals(packet.field())
                && !isValidFixedItemId(packet.value())) {
            player.displayClientMessage(
                    Component.translatable("gui.pjmbasemod.kit.admin.bad_item_id"), true);
            return packet.selectedId();
        }

        KitFixedItem held = null;
        if (operation == KitFixedEditor.Operation.ADD || operation == KitFixedEditor.Operation.CAPTURE) {
            held = heldFixedItem(player);
            if (held == null) return refuseEmptyHand(player, packet.selectedId());
        }

        KitConfig config = KitRegistry.get().config();
        Map<String, KitDefinition> kits = new LinkedHashMap<>(config.kits());
        KitDefinition kit = kits.getOrDefault(roleId, KitDefinition.empty(roleId));
        KitFixedEditor.Result result = KitFixedEditor.apply(kit.fixed(), operation,
                packet.weaponId(), packet.field(), packet.value(), packet.amount(),
                packet.selectedId(), held);
        if (!result.changed()) return result.selectedId();

        kits.put(roleId, new KitDefinition(roleId, kit.primary(), kit.sidearm(), kit.gear(), result.items()));
        KitRegistry.get().applyAndSave(new KitConfig(config.schemaVersion(), kits));
        return result.selectedId();
    }

    /**
     * Те же действия для записи снаряжения. Правила выбора (удаление переводит выбор на
     * соседнюю запись, переименование двигает выбор, пустой или занятый id — отказ) те же,
     * что у оружия: расхождение здесь означало бы «в одном слоте запись теряется молча,
     * в другом нет».
     */
    private static String applyGear(ServerPlayer player, KitAdminActionPacket packet,
                                    String roleId, String slot) {
        KitConfig config = KitRegistry.get().config();
        Map<String, KitDefinition> kits = new LinkedHashMap<>(config.kits());
        KitDefinition kit = kits.getOrDefault(roleId, KitDefinition.empty(roleId));

        List<KitGearItem> pool = new ArrayList<>(kit.gearPool(slot));
        int index = indexOf(gearIds(pool), packet.weaponId());
        String selected = packet.selectedId();

        switch (packet.action()) {
            case ADD_WEAPON -> {
                // У оружия заглушкой служит первый ствол ганпака; у снаряжения такой
                // «первой позиции реестра» нет, а запись с пустым itemId выпала бы при
                // следующей загрузке (KitGearItem.isValid) — правки админа исчезли бы молча.
                String itemId = heldItemId(player);
                if (itemId == null) return refuseEmptyHand(player, selected);
                KitGearItem added = new KitGearItem(nextFreeId(gearIds(pool), "gear"),
                        itemId, "", "", List.of(), "", 0, List.of(), heldNbt(player));
                pool.add(added);
                selected = added.id();
            }
            case REMOVE_WEAPON -> {
                if (index >= 0) {
                    boolean removingSelected = pool.get(index).id().equals(selected);
                    pool.remove(index);
                    if (removingSelected) {
                        selected = pool.isEmpty() ? "" : pool.get(Math.min(index, pool.size() - 1)).id();
                    }
                }
            }
            case MOVE_WEAPON -> {
                int target = index + packet.amount();
                if (index >= 0 && target >= 0 && target < pool.size()) {
                    pool.add(target, pool.remove(index));
                }
            }
            case SET_FIELD -> {
                if (index >= 0) {
                    if ("id".equals(packet.field())) {
                        String desired = packet.value().trim().toLowerCase(Locale.ROOT);
                        if (desired.isBlank()
                                || (!desired.equals(pool.get(index).id())
                                    && indexOf(gearIds(pool), desired) >= 0)) {
                            player.displayClientMessage(
                                    Component.translatable("gui.pjmbasemod.kit.admin.bad_id"), true);
                            return selected;
                        }
                        if (selected.equals(pool.get(index).id())) selected = desired;
                    }
                    pool.set(index, withGearField(pool.get(index), packet.field(), packet.value()));
                }
            }
            case CAPTURE_FROM_HAND -> {
                if (index >= 0) {
                    // Снаряжению годится любой предмет, а не только ствол TACZ.
                    String itemId = heldItemId(player);
                    if (itemId == null) return refuseEmptyHand(player, selected);
                    KitGearItem item = pool.get(index);
                    pool.set(index, new KitGearItem(item.id(), itemId, item.displayName(),
                            item.minRank(), item.allowedTeams(), item.permission(), 0, List.of(),
                            heldNbt(player)));
                }
            }
            case TOGGLE_AMMO -> {
                if (index >= 0) pool.set(index, toggleAmmo(pool.get(index), packet.field()));
            }
            case SET_AMMO_RANK -> {
                if (index >= 0) pool.set(index, setAmmoRank(pool.get(index), packet.field(), packet.value()));
            }
            // Обвесы, режим огня и магазины снаряжению не применимы — молча ничего не делаем,
            // экран таких действий для слота снаряжения не рисует.
            default -> { return selected; }
        }

        Map<String, List<KitGearItem>> gear = new LinkedHashMap<>(kit.gear());
        // Пустой слот в карту не пишем: KitDefinition всё равно выбросит его при нормализации.
        if (pool.isEmpty()) gear.remove(slot); else gear.put(slot, pool);
        kits.put(roleId, new KitDefinition(roleId, kit.primary(), kit.sidearm(), gear, kit.fixed()));
        KitRegistry.get().applyAndSave(new KitConfig(config.schemaVersion(), kits));
        return selected;
    }

    private static String refuseEmptyHand(ServerPlayer player, String selected) {
        player.displayClientMessage(
                Component.translatable("gui.pjmbasemod.kit.admin.no_item_in_hand"), true);
        return selected;
    }

    /**
     * Registry-id предмета в основной руке; {@code null} — рука пуста либо в ней ствол TACZ.
     *
     * <p>Ствол отвергаем: у всех стволов ганпака один и тот же registry-id
     * ({@code tacz:modern_kinetic_gun}), сама модель лежит в NBT. Запись снаряжения с таким id
     * сохранилась бы и выдалась бы пустым стволом без модели и данных — слоты снаряжения
     * настраиваются предметами, а стволы задаются в пулах оружия.</p>
     */
    @Nullable
    private static String heldItemId(ServerPlayer player) {
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held.isEmpty() || TaczCompat.isGun(held)) return null;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(held.getItem());
        return id == null ? null : id.toString();
    }

    /**
     * NBT предмета в руке. Именно оно и было потеряно раньше: рация и прочие curios носят
     * настройки в компонентах, и запись «только registry-id» выдавала пустую заготовку.
     */
    private static String heldNbt(ServerPlayer player) {
        return KitItemNbt.capture(player.getItemInHand(InteractionHand.MAIN_HAND),
                player.registryAccess());
    }

    /** Предмет из руки вместе с размером стака — стартовое количество для fixed-записи. */
    @Nullable
    private static KitFixedItem heldFixedItem(ServerPlayer player) {
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        String itemId = heldItemId(player);
        return itemId == null ? null : new KitFixedItem("", itemId, held.getCount(), heldNbt(player));
    }

    private static boolean isValidFixedItemId(String itemId) {
        ItemStack resolved = KitManager.resolveItem(itemId, 1);
        return !resolved.isEmpty() && !TaczCompat.isGun(resolved);
    }

    private static List<String> weaponIds(List<KitWeapon> pool) {
        List<String> ids = new ArrayList<>(pool.size());
        for (KitWeapon weapon : pool) ids.add(weapon.id());
        return ids;
    }

    private static List<String> gearIds(List<KitGearItem> pool) {
        List<String> ids = new ArrayList<>(pool.size());
        for (KitGearItem item : pool) ids.add(item.id());
        return ids;
    }

    private static int indexOf(List<String> ids, String id) {
        return ids.indexOf(id == null ? "" : id.toLowerCase(Locale.ROOT));
    }

    /** Свободный id вида {@code weapon1}/{@code gear1}: id вручную придумывать не нужно. */
    private static String nextFreeId(List<String> taken, String prefix) {
        for (int i = 1; i < 1000; i++) {
            String candidate = prefix + i;
            if (indexOf(taken, candidate) < 0) return candidate;
        }
        return prefix;
    }

    /**
     * Ствол новой записи — первый из ганпака. Заглушка-константа пережила бы сохранение,
     * но {@code KitRegistry.filterByTacz} выбросил бы запись при следующей перезагрузке,
     * и правки админа пропали бы молча.
     */
    private static String defaultGunId() {
        List<String> guns = TaczCompat.allGunIds();
        return guns.isEmpty() ? "tacz:ak47" : guns.get(0);
    }

    private static KitWeapon withField(KitWeapon weapon, String field, String value) {
        return switch (field) {
            case "id" -> new KitWeapon(value, weapon.gunId(), weapon.displayName(), weapon.minRank(),
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), weapon.attachments(),
                    weapon.permission());
            case "gunId" -> new KitWeapon(weapon.id(), value, weapon.displayName(), weapon.minRank(),
                    // Ствол сменился — прежний белый список обвесов к нему не относится.
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), Map.of(), weapon.permission());
            case "displayName" -> new KitWeapon(weapon.id(), weapon.gunId(), value, weapon.minRank(),
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), weapon.attachments(),
                    weapon.permission());
            case "minRank" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), value,
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), weapon.attachments(),
                    weapon.permission());
            case "fireMode" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), value, weapon.magazines(), weapon.allowedTeams(), weapon.attachments(),
                    weapon.permission());
            case "magazines" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), parseInt(value), weapon.allowedTeams(),
                    weapon.attachments(), weapon.permission());
            case "permission" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(),
                    weapon.attachments(), value);
            case "teams" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), weapon.magazines(),
                    toggleTeam(weapon.allowedTeams(), value), weapon.attachments(), weapon.permission());
            default -> weapon;
        };
    }

    /** Поля записи снаряжения. Режима огня, магазинов и обвесов у неё нет. */
    private static KitGearItem withGearField(KitGearItem item, String field, String value) {
        return switch (field) {
            case "id" -> new KitGearItem(value, item.itemId(), item.displayName(), item.minRank(),
                    item.allowedTeams(), item.permission(), item.ammoCount(), item.ammo(), item.nbt());
            // Предмет сменился — прежний белый список патронов и NBT к нему не относятся.
            case "itemId" -> new KitGearItem(item.id(), value, item.displayName(), item.minRank(),
                    item.allowedTeams(), item.permission(), 0, List.of(), "");
            case "displayName" -> new KitGearItem(item.id(), item.itemId(), value, item.minRank(),
                    item.allowedTeams(), item.permission(), item.ammoCount(), item.ammo(), item.nbt());
            case "minRank" -> new KitGearItem(item.id(), item.itemId(), item.displayName(), value,
                    item.allowedTeams(), item.permission(), item.ammoCount(), item.ammo(), item.nbt());
            case "permission" -> new KitGearItem(item.id(), item.itemId(), item.displayName(),
                    item.minRank(), item.allowedTeams(), value, item.ammoCount(), item.ammo(), item.nbt());
            case "teams" -> new KitGearItem(item.id(), item.itemId(), item.displayName(),
                    item.minRank(), toggleTeam(item.allowedTeams(), value), item.permission(),
                    item.ammoCount(), item.ammo(), item.nbt());
            case "nbt" -> new KitGearItem(item.id(), item.itemId(), item.displayName(),
                    item.minRank(), item.allowedTeams(), item.permission(), item.ammoCount(),
                    item.ammo(), value);
            case "ammoCount" -> {
                ItemStack stack = KitManager.resolveItem(item.itemId(), 1);
                ItemStack ammo = SbwGunCompat.ammoForGun(stack);
                // У записи без боеприпаса (граната, аптечка) то же поле — размер выдаваемого
                // стака, и потолок ему даёт сам предмет. Прежний общий кламп по maxAmmoCount
                // возвращал для такой записи ноль, то есть количество гранат не менялось вовсе.
                int max = ammo.isEmpty()
                        ? Math.max(1, stack.getMaxStackSize()) : KitManager.maxAmmoCount(ammo);
                int count = Math.max(0, Math.min(parseInt(value), max));
                yield new KitGearItem(item.id(), item.itemId(), item.displayName(),
                        item.minRank(), item.allowedTeams(), item.permission(), count, item.ammo(),
                        item.nbt());
            }
            default -> item;
        };
    }

    private static KitGearItem toggleAmmo(KitGearItem item, String ammoItemId) {
        List<KitAttachment> options = new ArrayList<>(item.ammo());
        if (!options.removeIf(option -> option.id().equalsIgnoreCase(ammoItemId))) {
            options.add(new KitAttachment(ammoItemId, "", ""));
        }
        return new KitGearItem(item.id(), item.itemId(), item.displayName(), item.minRank(),
                item.allowedTeams(), item.permission(), item.ammoCount(), options, item.nbt());
    }

    private static KitGearItem setAmmoRank(KitGearItem item, String ammoItemId, String rankId) {
        List<KitAttachment> options = new ArrayList<>();
        for (KitAttachment option : item.ammo()) {
            options.add(option.id().equalsIgnoreCase(ammoItemId)
                    ? new KitAttachment(option.id(), option.displayName(), rankId, option.permission())
                    : option);
        }
        return new KitGearItem(item.id(), item.itemId(), item.displayName(), item.minRank(),
                item.allowedTeams(), item.permission(), item.ammoCount(), options, item.nbt());
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static List<String> toggleTeam(List<String> allowedTeams, String teamId) {
        List<String> teams = new ArrayList<>(allowedTeams);
        String key = teamId.toLowerCase(Locale.ROOT);
        if (!teams.remove(key)) teams.add(key);
        return teams;
    }

    /** Забирает ствол из руки со всеми надетыми обвесами. {@code null} — в руке не ствол. */
    private static KitWeapon captureFromHand(ServerPlayer player, KitWeapon weapon) {
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        TaczCompat.CapturedGun captured = TaczCompat.captureGun(held);
        if (captured == null) return null;

        Map<String, List<KitAttachment>> attachments = new LinkedHashMap<>();
        captured.attachments().forEach((slot, attachmentId) ->
                attachments.put(slot, List.of(new KitAttachment(attachmentId, "", ""))));

        return new KitWeapon(weapon.id(), captured.gunId(), weapon.displayName(), weapon.minRank(),
                captured.fireMode() == null ? "" : captured.fireMode(),
                weapon.magazines(), weapon.allowedTeams(), attachments, weapon.permission());
    }

    private static KitWeapon toggleAttachment(KitWeapon weapon, String attachSlot, String attachmentId) {
        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>(weapon.attachments());
        List<KitAttachment> list = new ArrayList<>(slots.getOrDefault(attachSlot, List.of()));
        boolean removed = list.removeIf(a -> a.id().equalsIgnoreCase(attachmentId));
        if (!removed) list.add(new KitAttachment(attachmentId, "", ""));
        if (list.isEmpty()) slots.remove(attachSlot); else slots.put(attachSlot, list);
        return new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), weapon.minRank(),
                weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), slots, weapon.permission());
    }

    private static KitWeapon setAttachmentRank(KitWeapon weapon, String attachmentId, String rankId) {
        return mapAttachments(weapon, attachmentId, a ->
                new KitAttachment(a.id(), a.displayName(), rankId, a.permission()));
    }

    private static KitWeapon setAttachmentPermission(KitWeapon weapon, String attachmentId, String permission) {
        return mapAttachments(weapon, attachmentId, a ->
                new KitAttachment(a.id(), a.displayName(), a.minRank(), permission));
    }

    private static KitWeapon mapAttachments(KitWeapon weapon, String attachmentId,
                                            java.util.function.UnaryOperator<KitAttachment> edit) {
        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>();
        weapon.attachments().forEach((slot, list) -> {
            List<KitAttachment> updated = new ArrayList<>();
            for (KitAttachment attachment : list) {
                updated.add(attachment.id().equalsIgnoreCase(attachmentId)
                        ? edit.apply(attachment) : attachment);
            }
            slots.put(slot, updated);
        });
        return new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), weapon.minRank(),
                weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), slots, weapon.permission());
    }

    /** Снимок редактора: записи роли плюс справочники для выпадашек. */
    public static KitAdminSnapshot buildSnapshot(ServerPlayer admin, String roleId, String slot,
                                                 String weaponId) {
        KitDefinition kit = KitRegistry.get().kit(roleId);
        List<String> gearSlots = gearSlots(admin);
        // Открытый слот нормализуется здесь же: неизвестный (в том числе пустой на OPEN)
        // падает на primary — то же поведение, что у slotName() на клиенте.
        String open = slot == null ? "" : slot.trim().toLowerCase(Locale.ROOT);
        if (!KitDefinition.isWeaponSlot(open) && !KitAdminSnapshot.FIXED_SLOT.equals(open)
                && !gearSlots.contains(open)) open = "primary";
        boolean fixedSlot = KitAdminSnapshot.FIXED_SLOT.equals(open);
        boolean gearSlot = !fixedSlot && !KitDefinition.isWeaponSlot(open);
        boolean sidearm = "sidearm".equals(open);

        String selectedId;
        if (fixedSlot) selectedId = resolveSelected(fixedIds(kit.fixed()), weaponId);
        else if (gearSlot) selectedId = resolveSelected(gearIds(kit.gearPool(open)), weaponId);
        else selectedId = resolveSelected(weaponIds(kit.pool(open)), weaponId);

        List<String> roles = new ArrayList<>();
        for (CombatRole role : CombatRole.values()) roles.add(role.id());

        List<String> ranks = new ArrayList<>();
        for (RankDefinition rank : RankRegistry.get().config().ranks()) ranks.add(rank.id());

        List<String> teams = new ArrayList<>();
        for (Config.ConfiguredTeam team : Teams.all()) teams.add(team.id());

        Map<String, List<KitAdminSnapshot.GearRow>> gear = new LinkedHashMap<>();
        for (String gearSlotId : gearSlots) {
            gear.put(gearSlotId, gearRows(kit.gearPool(gearSlotId),
                    gearSlot && gearSlotId.equals(open) ? selectedId : ""));
        }

        return new KitAdminSnapshot(roleId, open, selectedId, roles,
                rows(kit.primary(), !fixedSlot && !gearSlot && !sidearm ? selectedId : ""),
                rows(kit.sidearm(), sidearm ? selectedId : ""),
                gearSlots, gear, fixedRows(kit.fixed()),
                TaczCompat.allGunIds(), ranks, teams);
    }

    /**
     * Выбранная запись: по id, иначе последняя в пуле (клиент после добавления и удаления
     * не знает id новой записи). Правило живёт только здесь — клиент читает готовый
     * {@code selectedId} из снимка и своего варианта не считает.
     */
    private static String resolveSelected(List<String> ids, String weaponId) {
        if (ids.isEmpty()) return "";
        int index = indexOf(ids, weaponId);
        return index >= 0 ? ids.get(index) : ids.get(ids.size() - 1);
    }

    /**
     * Строки пула снаряжения. Кандидаты боеприпасов, как и кандидаты обвесов, собираются
     * только для {@code expandId}: у РПГ их немного, но правило одно на всю подсистему.
     */
    private static List<KitAdminSnapshot.GearRow> gearRows(List<KitGearItem> pool, String expandId) {
        List<KitAdminSnapshot.GearRow> rows = new ArrayList<>();
        for (KitGearItem item : pool) {
            ItemStack stack = KitManager.resolveItem(item.itemId(), 1);
            ItemStack ammo = SbwGunCompat.ammoForGun(stack);
            ResourceLocation ammoId = ammo.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(ammo.getItem());
            rows.add(new KitAdminSnapshot.GearRow(item.id(), item.itemId(), item.displayName(),
                    item.minRank(), item.permission(), item.allowedTeams(),
                    // У записи без боеприпаса то же поле — размер стака (гранаты, аптечки),
                    // и обрезать его по вместимости боезапаса нечем: показываем как есть.
                    ammo.isEmpty() ? item.ammoCount() : KitManager.effectiveAmmoCount(item, ammo),
                    ammoId == null ? "" : ammoId.toString(),
                    item.id().equals(expandId) ? ammoCandidates(item, stack) : List.of(),
                    item.nbt()));
        }
        return rows;
    }

    /**
     * Типы боеприпаса, которые принимает сам ствол SBW, с отметкой белого списка. Список
     * кандидатов берётся у оружия, а не вводится руками: несовместимая ракета в конфиг
     * тогда просто не попадёт.
     */
    private static List<KitAdminSnapshot.AttachmentRow> ammoCandidates(KitGearItem item, ItemStack gun) {
        List<ItemStack> options = SbwGunCompat.ammoOptions(gun);
        if (options.isEmpty()) return List.of();
        List<KitAdminSnapshot.AttachmentRow> rows = new ArrayList<>(options.size());
        for (ItemStack option : options) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(option.getItem());
            if (id == null) continue;
            KitAttachment allowed = item.ammoOption(id.toString());
            rows.add(new KitAdminSnapshot.AttachmentRow(id.toString(), allowed != null,
                    allowed == null ? "" : allowed.minRank(),
                    allowed == null ? "" : allowed.permission()));
        }
        return rows;
    }

    private static List<String> fixedIds(List<KitFixedItem> items) {
        List<String> ids = new ArrayList<>(items.size());
        for (KitFixedItem item : items) ids.add(item.id());
        return ids;
    }

    private static List<KitAdminSnapshot.FixedRow> fixedRows(List<KitFixedItem> items) {
        List<KitAdminSnapshot.FixedRow> rows = new ArrayList<>(items.size());
        for (KitFixedItem item : items) {
            rows.add(new KitAdminSnapshot.FixedRow(item.id(), item.itemId(), item.count(), item.nbt()));
        }
        return rows;
    }

    /**
     * Строки пула. Кандидаты обвесов собираются только для {@code expandId}: редактор рисует
     * обвесы одной выбранной записи, а перебор всего ганпака на каждую запись пула раздувал бы
     * пакет до мегабайтов на каждый клик.
     */
    private static List<KitAdminSnapshot.WeaponRow> rows(List<KitWeapon> pool, String expandId) {
        List<KitAdminSnapshot.WeaponRow> rows = new ArrayList<>();
        for (KitWeapon weapon : pool) {
            rows.add(new KitAdminSnapshot.WeaponRow(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), weapon.magazines(), weapon.permission(),
                    weapon.allowedTeams(),
                    weapon.id().equals(expandId) ? candidates(weapon) : Map.of()));
        }
        return rows;
    }

    /** Совместимые с этим стволом обвесы по слотам: админ отмечает галочками, а не вбивает id. */
    private static Map<String, List<KitAdminSnapshot.AttachmentRow>> candidates(KitWeapon weapon) {
        Map<String, List<KitAdminSnapshot.AttachmentRow>> attachments = new LinkedHashMap<>();
        for (String slot : TaczCompat.attachmentSlots(weapon.gunId())) {
            List<KitAdminSnapshot.AttachmentRow> candidates = new ArrayList<>();
            for (String attachmentId : TaczCompat.allAttachmentIds()) {
                // attachmentFits — совместимость «ствол↔обвес», слота она не знает. Без сверки
                // типа самого обвеса каждая строка получала бы один и тот же полный список,
                // и глушитель можно было бы отметить в строке прицела.
                if (!slot.equalsIgnoreCase(TaczCompat.attachmentType(attachmentId))) continue;
                if (!TaczCompat.attachmentFits(weapon.gunId(), attachmentId)) continue;
                KitAttachment allowed = weapon.attachment(slot, attachmentId);
                candidates.add(new KitAdminSnapshot.AttachmentRow(attachmentId, allowed != null,
                        allowed == null ? "" : allowed.minRank(),
                        allowed == null ? "" : allowed.permission()));
            }
            if (!candidates.isEmpty()) attachments.put(slot, candidates);
        }
        return attachments;
    }
}
