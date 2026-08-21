package ru.liko.pjmbasemod.common.kit;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Выбор игрока внутри кита роли: ссылки на id записей пула, выбранные обвесы по слотам,
 * выбранное снаряжение по слотам ({@code helmet}/{@code chest}/... и {@code curio:<id>})
 * и выбранный тип боеприпаса к нему ({@code ammo}: слот снаряжения → registry-id патрона).
 * NBT здесь не хранится — стволы собираются заново при каждой выдаче.
 */
public record Loadout(String primaryId, String sidearmId,
                      Map<String, String> primaryAttachments,
                      Map<String, String> sidearmAttachments,
                      Map<String, String> gear,
                      List<String> specialistItems,
                      Map<String, String> ammo) {

    private static final String SPECIALIST_SLOT = "class_item";

    public Loadout {
        primaryId = primaryId == null ? "" : primaryId.trim().toLowerCase(Locale.ROOT);
        sidearmId = sidearmId == null ? "" : sidearmId.trim().toLowerCase(Locale.ROOT);
        primaryAttachments = copyLower(primaryAttachments);
        sidearmAttachments = copyLower(sidearmAttachments);
        Map<String, String> normalizedGear = new LinkedHashMap<>(copyLower(gear));
        List<String> normalizedSpecialist = copyIds(specialistItems);
        // Старые loadouts.json хранили один предмет специалиста как обычный gear-слот.
        // Читаем такую запись без потери выбора, но в новом снимке/файле пишем уже список.
        String legacySpecialist = normalizedGear.remove(SPECIALIST_SLOT);
        if (normalizedSpecialist.isEmpty() && legacySpecialist != null && !legacySpecialist.isBlank()) {
            normalizedSpecialist = List.of(legacySpecialist);
        }
        gear = Map.copyOf(normalizedGear);
        specialistItems = normalizedSpecialist;
        ammo = copyLower(ammo);
    }

    /** Совместимость старых вызовов и файлов без выбора боеприпаса. */
    public Loadout(String primaryId, String sidearmId, Map<String, String> primaryAttachments,
                   Map<String, String> sidearmAttachments, Map<String, String> gear) {
        this(primaryId, sidearmId, primaryAttachments, sidearmAttachments, gear, List.of(), Map.of());
    }

    /** Совместимость сетевого и файлового формата до списка предметов специалиста. */
    public Loadout(String primaryId, String sidearmId, Map<String, String> primaryAttachments,
                   Map<String, String> sidearmAttachments, Map<String, String> gear,
                   Map<String, String> ammo) {
        this(primaryId, sidearmId, primaryAttachments, sidearmAttachments, gear, List.of(), ammo);
    }

    private static Map<String, String> copyLower(Map<String, String> source) {
        Map<String, String> result = new LinkedHashMap<>();
        if (source != null) {
            source.forEach((slot, id) -> {
                if (slot == null || slot.isBlank() || id == null || id.isBlank()) return;
                result.put(slot.trim().toLowerCase(Locale.ROOT), id.trim().toLowerCase(Locale.ROOT));
            });
        }
        return Map.copyOf(result);
    }

    private static List<String> copyIds(List<String> source) {
        Set<String> result = new LinkedHashSet<>();
        if (source != null) {
            for (String id : source) {
                if (id != null && !id.isBlank()) result.add(id.trim().toLowerCase(Locale.ROOT));
            }
        }
        return List.copyOf(result);
    }

    public static Loadout empty() {
        return new Loadout("", "", Map.of(), Map.of(), Map.of(), List.of(), Map.of());
    }

    /** Обвесы слота: {@code "primary"} или {@code "sidearm"}. */
    public Map<String, String> attachments(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearmAttachments : primaryAttachments;
    }

    /** Id записи слота: {@code "primary"} или {@code "sidearm"}. */
    public String weaponId(String slot) {
        return "sidearm".equalsIgnoreCase(slot) ? sidearmId : primaryId;
    }

    public Loadout withWeapon(String slot, String weaponId) {
        return "sidearm".equalsIgnoreCase(slot)
                ? new Loadout(primaryId, weaponId, primaryAttachments, Map.of(), gear, specialistItems, ammo)
                : new Loadout(weaponId, sidearmId, Map.of(), sidearmAttachments, gear, specialistItems, ammo);
    }

    public Loadout withAttachment(String slot, String attachmentSlot, String attachmentId) {
        // Не можем установить/удалить обвес в null-слоте — слота не существует
        if (attachmentSlot == null || attachmentSlot.isBlank()) {
            return this;
        }
        Map<String, String> updated = new LinkedHashMap<>(attachments(slot));
        if (attachmentId == null || attachmentId.isBlank()) {
            updated.remove(attachmentSlot.toLowerCase(Locale.ROOT));
        } else {
            updated.put(attachmentSlot.toLowerCase(Locale.ROOT), attachmentId);
        }
        return "sidearm".equalsIgnoreCase(slot)
                ? new Loadout(primaryId, sidearmId, primaryAttachments, updated, gear, specialistItems, ammo)
                : new Loadout(primaryId, sidearmId, updated, sidearmAttachments, gear, specialistItems, ammo);
    }

    /** Полностью заменяет карту обвесов одного оружейного слота, не меняя остальной лоадаут. */
    public Loadout withAttachments(String slot, Map<String, String> attachments) {
        Map<String, String> replacement = attachments == null ? Map.of() : attachments;
        return "sidearm".equalsIgnoreCase(slot)
                ? new Loadout(primaryId, sidearmId, primaryAttachments, replacement, gear, specialistItems, ammo)
                : new Loadout(primaryId, sidearmId, replacement, sidearmAttachments, gear, specialistItems, ammo);
    }

    /** Id выбранной записи снаряжения слота; пусто — не выбрано, до серверной ревалидации. */
    public String gearId(String slot) {
        String key = slot == null ? "" : slot.trim().toLowerCase(Locale.ROOT);
        if (SPECIALIST_SLOT.equals(key)) return specialistItems.isEmpty() ? "" : specialistItems.getFirst();
        return gear.getOrDefault(key, "");
    }

    /** Выбранные предметы специалиста; в отличие от брони их можно взять несколько. */
    public List<String> specialistItemIds() {
        return specialistItems;
    }

    public boolean hasSpecialistItem(String itemId) {
        return specialistItems.contains(itemId == null ? "" : itemId.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Возвращает лоадаут с изменённым выбором снаряжения слота; пустой/{@code null} id — снимает
     * выбор. Выбор боеприпаса этого слота при этом сбрасывается: у другой записи пула другое
     * оружие и другой белый список патронов, и старая ракета к нему уже не относится.
     */
    public Loadout withGear(String slot, String itemId) {
        if (slot == null || slot.isBlank()) return this;
        if (SPECIALIST_SLOT.equalsIgnoreCase(slot)) {
            Map<String, String> ammoUpdated = new LinkedHashMap<>(ammo);
            ammoUpdated.remove(SPECIALIST_SLOT);
            return new Loadout(primaryId, sidearmId, primaryAttachments, sidearmAttachments, gear,
                    itemId == null || itemId.isBlank() ? List.of() : List.of(itemId), ammoUpdated);
        }
        Map<String, String> updated = new LinkedHashMap<>(gear);
        Map<String, String> ammoUpdated = new LinkedHashMap<>(ammo);
        String key = slot.trim().toLowerCase(Locale.ROOT);
        ammoUpdated.remove(key);
        if (itemId == null || itemId.isBlank()) {
            updated.remove(key);
        } else {
            updated.put(key, itemId);
        }
        return new Loadout(primaryId, sidearmId, primaryAttachments, sidearmAttachments,
                updated, specialistItems, ammoUpdated);
    }

    /** Добавляет либо снимает отдельный предмет специалиста, не меняя остальные отметки. */
    public Loadout withSpecialistItem(String itemId, boolean selected) {
        if (itemId == null || itemId.isBlank()) return this;
        String normalized = itemId.trim().toLowerCase(Locale.ROOT);
        List<String> updated = new java.util.ArrayList<>(specialistItems);
        if (selected) {
            if (!updated.contains(normalized)) updated.add(normalized);
        } else {
            updated.remove(normalized);
        }
        return new Loadout(primaryId, sidearmId, primaryAttachments, sidearmAttachments, gear, updated, ammo);
    }

    /** Registry-id выбранного боеприпаса слота снаряжения; пусто — выбора нет. */
    public String ammoId(String slot) {
        return ammo.getOrDefault(slot == null ? "" : slot.trim().toLowerCase(Locale.ROOT), "");
    }

    /** Возвращает лоадаут с изменённым боеприпасом слота; пустой id — снимает выбор. */
    public Loadout withAmmo(String slot, String ammoItemId) {
        if (slot == null || slot.isBlank()) return this;
        Map<String, String> updated = new LinkedHashMap<>(ammo);
        String key = slot.trim().toLowerCase(Locale.ROOT);
        if (ammoItemId == null || ammoItemId.isBlank()) {
            updated.remove(key);
        } else {
            updated.put(key, ammoItemId);
        }
        return new Loadout(primaryId, sidearmId, primaryAttachments, sidearmAttachments,
                gear, specialistItems, updated);
    }
}
