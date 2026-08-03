package ru.liko.pjmbasemod.common.kit;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Кит одной боевой роли: пулы выбираемого оружия и фиксированное снаряжение.
 *
 * @param roleId  id роли ({@code CombatRole.id()})
 * @param primary пул основного оружия
 * @param sidearm пул пистолетов
 * @param fixed   невыбираемое снаряжение
 */
public record KitDefinition(String roleId, List<KitWeapon> primary,
                            List<KitWeapon> sidearm, List<KitFixedItem> fixed) {

    public KitDefinition {
        roleId = roleId == null ? "" : roleId.trim().toLowerCase(Locale.ROOT);
        primary = dedupe(primary);
        sidearm = dedupe(sidearm);

        List<KitFixedItem> items = new ArrayList<>();
        if (fixed != null) {
            for (KitFixedItem item : fixed) {
                if (item != null && item.isValid()) items.add(item);
            }
        }
        fixed = List.copyOf(items);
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

    /** Пул слота по имени: {@code "primary"} или {@code "sidearm"}. */
    public List<KitWeapon> pool(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearm : primary;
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

    public static KitDefinition empty(String roleId) {
        return new KitDefinition(roleId, List.of(), List.of(), List.of());
    }
}
