package ru.liko.pjmbasemod.common.kit;

import java.util.Locale;

/** Нормализация настраиваемого ключа доступа к записи кита. */
public final class KitPermission {

    private KitPermission() {}

    public static String normalize(String raw) {
        if (raw == null) return "";
        return raw.trim().toLowerCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_')
                .replaceAll("[^a-z0-9_]", "");
    }

    /** Путь без MODID; полный узел: {@code pjmbasemod.kit.perm.<key>}. */
    public static String permissionPath(String raw) {
        String key = normalize(raw);
        return key.isBlank() ? "" : "kit.perm." + key;
    }
}
