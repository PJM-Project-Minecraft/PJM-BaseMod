package ru.liko.pjmbasemod.common.kit;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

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
                      Map<String, String> ammo) {

    public Loadout {
        primaryId = primaryId == null ? "" : primaryId.trim().toLowerCase(Locale.ROOT);
        sidearmId = sidearmId == null ? "" : sidearmId.trim().toLowerCase(Locale.ROOT);
        primaryAttachments = copyLower(primaryAttachments);
        sidearmAttachments = copyLower(sidearmAttachments);
        gear = copyLower(gear);
        ammo = copyLower(ammo);
    }

    /** Совместимость старых вызовов и файлов без выбора боеприпаса. */
    public Loadout(String primaryId, String sidearmId, Map<String, String> primaryAttachments,
                   Map<String, String> sidearmAttachments, Map<String, String> gear) {
        this(primaryId, sidearmId, primaryAttachments, sidearmAttachments, gear, Map.of());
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

    public static Loadout empty() {
        return new Loadout("", "", Map.of(), Map.of(), Map.of(), Map.of());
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
                ? new Loadout(primaryId, weaponId, primaryAttachments, Map.of(), gear, ammo)
                : new Loadout(weaponId, sidearmId, Map.of(), sidearmAttachments, gear, ammo);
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
                ? new Loadout(primaryId, sidearmId, primaryAttachments, updated, gear, ammo)
                : new Loadout(primaryId, sidearmId, updated, sidearmAttachments, gear, ammo);
    }

    /** Полностью заменяет карту обвесов одного оружейного слота, не меняя остальной лоадаут. */
    public Loadout withAttachments(String slot, Map<String, String> attachments) {
        Map<String, String> replacement = attachments == null ? Map.of() : attachments;
        return "sidearm".equalsIgnoreCase(slot)
                ? new Loadout(primaryId, sidearmId, primaryAttachments, replacement, gear, ammo)
                : new Loadout(primaryId, sidearmId, replacement, sidearmAttachments, gear, ammo);
    }

    /** Id выбранной записи снаряжения слота; пусто — не выбрано (законное состояние). */
    public String gearId(String slot) {
        return gear.getOrDefault(slot == null ? "" : slot.trim().toLowerCase(Locale.ROOT), "");
    }

    /**
     * Возвращает лоадаут с изменённым выбором снаряжения слота; пустой/{@code null} id — снимает
     * выбор. Выбор боеприпаса этого слота при этом сбрасывается: у другой записи пула другое
     * оружие и другой белый список патронов, и старая ракета к нему уже не относится.
     */
    public Loadout withGear(String slot, String itemId) {
        if (slot == null || slot.isBlank()) return this;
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
                updated, ammoUpdated);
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
        return new Loadout(primaryId, sidearmId, primaryAttachments, sidearmAttachments, gear, updated);
    }
}
