package ru.liko.pjmbasemod.common.kit;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Выбор игрока внутри кита роли: ссылки на id записей пула и выбранные обвесы по слотам.
 * NBT здесь не хранится — стволы собираются заново при каждой выдаче.
 */
public record Loadout(String primaryId, String sidearmId,
                      Map<String, String> primaryAttachments,
                      Map<String, String> sidearmAttachments) {

    public Loadout {
        primaryId = primaryId == null ? "" : primaryId.trim().toLowerCase(Locale.ROOT);
        sidearmId = sidearmId == null ? "" : sidearmId.trim().toLowerCase(Locale.ROOT);
        primaryAttachments = copyLower(primaryAttachments);
        sidearmAttachments = copyLower(sidearmAttachments);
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
        return new Loadout("", "", Map.of(), Map.of());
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
                ? new Loadout(primaryId, weaponId, primaryAttachments, Map.of())
                : new Loadout(weaponId, sidearmId, Map.of(), sidearmAttachments);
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
                ? new Loadout(primaryId, sidearmId, primaryAttachments, updated)
                : new Loadout(primaryId, sidearmId, updated, sidearmAttachments);
    }
}
