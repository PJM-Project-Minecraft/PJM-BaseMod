package ru.liko.pjmbasemod.common.kit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Кит одной боевой роли: пулы выбираемого оружия и снаряжения плюс фиксированное снаряжение.
 *
 * @param roleId  id роли ({@code CombatRole.id()})
 * @param primary пул основного оружия
 * @param sidearm пул пистолетов
 * @param gear    пулы снаряжения по id слота ({@code helmet}/{@code chest}/{@code legs}/
 *                {@code boots} для брони, {@code curio:<id>} для curios-слотов)
 * @param fixed   невыбираемое снаряжение
 */
public record KitDefinition(String roleId, List<KitWeapon> primary, List<KitWeapon> sidearm,
                            Map<String, List<KitGearItem>> gear, List<KitFixedItem> fixed) {

    public KitDefinition {
        roleId = roleId == null ? "" : roleId.trim().toLowerCase(Locale.ROOT);
        primary = dedupe(primary);
        sidearm = dedupe(sidearm);
        gear = normalizeGear(gear);

        List<KitFixedItem> items = new ArrayList<>();
        Set<String> fixedIds = new LinkedHashSet<>();
        if (fixed != null) {
            for (KitFixedItem item : fixed) {
                if (item == null || !item.isValid()) continue;
                String id = item.id();
                if (id.isBlank() || !fixedIds.add(id)) {
                    id = nextFixedId(fixedIds);
                    fixedIds.add(id);
                }
                items.add(new KitFixedItem(id, item.itemId(), item.count(), item.nbt()));
            }
        }
        fixed = List.copyOf(items);
    }

    private static String nextFixedId(Set<String> taken) {
        for (int i = 1; i < 100_000; i++) {
            String candidate = "fixed" + i;
            if (!taken.contains(candidate)) return candidate;
        }
        return "fixed" + taken.size();
    }

    /** Выкидывает невалидные записи и повторяющиеся id, сохраняя первое вхождение. */
    private static List<KitWeapon> dedupe(List<KitWeapon> source) {
        List<KitWeapon> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (source != null) {
            for (KitWeapon weapon : source) {
                if (weapon == null || !weapon.isValid()) continue;
                if (!seen.add(weapon.id())) continue;
                result.add(weapon);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Нормализует пулы снаряжения по слотам: id слота — в нижний регистр, невалидные записи
     * (пустой {@code id} или {@code itemId}) и повторяющиеся id внутри слота выброшены,
     * слоты без единой валидной записи в карту не попадают.
     */
    private static Map<String, List<KitGearItem>> normalizeGear(Map<String, List<KitGearItem>> source) {
        Map<String, List<KitGearItem>> result = new LinkedHashMap<>();
        if (source != null) {
            source.forEach((slot, list) -> {
                if (slot == null || slot.isBlank() || list == null) return;
                List<KitGearItem> valid = new ArrayList<>();
                Set<String> seen = new LinkedHashSet<>();
                for (KitGearItem item : list) {
                    if (item == null || !item.isValid()) continue;
                    if (!seen.add(item.id())) continue;
                    valid.add(item);
                }
                if (!valid.isEmpty()) result.put(slot.trim().toLowerCase(Locale.ROOT), List.copyOf(valid));
            });
        }
        return Map.copyOf(result);
    }

    /** Слот оружия — только {@code primary} и {@code sidearm}; слот снаряжения им не является. */
    public static boolean isWeaponSlot(String slot) {
        return "primary".equalsIgnoreCase(slot) || "sidearm".equalsIgnoreCase(slot);
    }

    /**
     * Пул слота по имени: {@code "primary"} или {@code "sidearm"}. Любой другой слот (слот
     * снаряжения, опечатка) — пустой список, а <b>не</b> {@code primary}: прежняя развилка
     * «всё, что не sidearm — primary» с появлением слотов снаряжения означала бы, что действие
     * в слоте {@code helmet} правит пул основного оружия.
     */
    public List<KitWeapon> pool(String slot) {
        if ("sidearm".equalsIgnoreCase(slot)) return sidearm;
        return "primary".equalsIgnoreCase(slot) ? primary : List.of();
    }

    /** Запись пула по id; {@code null} — нет такой. */
    public KitWeapon weapon(String slot, String weaponId) {
        if (weaponId == null) return null;
        String needle = weaponId.toLowerCase(Locale.ROOT);
        for (KitWeapon weapon : pool(slot)) {
            if (weapon.id().equals(needle)) return weapon;
        }
        return null;
    }

    /** Пул снаряжения слота; несуществующий слот — пустой список. */
    public List<KitGearItem> gearPool(String slot) {
        List<KitGearItem> pool = gear.get(slot == null ? "" : slot.trim().toLowerCase(Locale.ROOT));
        return pool == null ? List.of() : pool;
    }

    /** Запись снаряжения слота по id; {@code null} — нет такой. */
    public KitGearItem gearItem(String slot, String id) {
        if (id == null) return null;
        String needle = id.toLowerCase(Locale.ROOT);
        for (KitGearItem item : gearPool(slot)) {
            if (item.id().equals(needle)) return item;
        }
        return null;
    }

    public static KitDefinition empty(String roleId) {
        return new KitDefinition(roleId, List.of(), List.of(), Map.of(), List.of());
    }
}
