package ru.liko.pjmbasemod.common.kit;

import java.util.Locale;

/** Нормализация настраиваемого ключа доступа к записи кита. */
public final class KitPermission {

    private static final String FULL_PREFIX = "pjmbasemod.kit.perm.";
    private static final String PATH_PREFIX = "kit.perm.";
    /** Ранее UI удалял точки до распознавания полного пути и сохранял такое значение. */
    private static final String LEGACY_MANGLED_PREFIX = "pjmbasemodkitperm";

    private KitPermission() {}

    public static String normalize(String raw) {
        if (raw == null) return "";
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith(FULL_PREFIX)) {
            value = value.substring(FULL_PREFIX.length());
        } else if (value.startsWith(PATH_PREFIX)) {
            value = value.substring(PATH_PREFIX.length());
        } else if (value.startsWith(LEGACY_MANGLED_PREFIX)) {
            value = value.substring(LEGACY_MANGLED_PREFIX.length());
        }
        return value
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
