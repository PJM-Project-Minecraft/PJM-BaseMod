package ru.liko.pjmbasemod.client.compat;

import net.neoforged.fml.ModList;

import java.lang.reflect.Field;

/**
 * Мягкая интеграция с Voxy: дальность рендера дальних призраков ракет берётся из того же
 * слайдера «SBW entity distance», что и у SuperbWarfare (`VoxyConfig.sbwEntityRenderDistance`).
 * Отдельной настройки в моде нет намеренно — обе системы дальнего рендера обязаны обрезаться
 * по одной границе.
 *
 * <p>Призраки имеют смысл только когда Voxy реально рисует дальний ландшафт: без него ракета
 * висела бы в тумане за пределами ванильного прогруза. Поэтому если Voxy не установлен ЛИБО
 * его рендер выключен — дистанция нулевая и призраки не рисуются вовсе.
 */
public final class VoxyCompat {

    private static boolean initialized;
    private static boolean voxyLoaded;
    private static Field configField;
    private static Field distanceField;
    private static Field enabledField;
    private static Field enableRenderingField;

    private VoxyCompat() {}

    private static void init() {
        initialized = true;
        if (!ModList.get().isLoaded("voxy")) return;
        voxyLoaded = true;
        try {
            Class<?> config = Class.forName("me.cortex.voxy.client.config.VoxyConfig");
            configField = config.getField("CONFIG");
            distanceField = config.getField("sbwEntityRenderDistance");
            // Мастер-тумблер и тумблер рендера мира. Отсутствие поля (другая версия Voxy)
            // не должно ломать фичу — читаем «мягко», отсутствующий флаг считаем включённым.
            enabledField = fieldOrNull(config, "enabled");
            enableRenderingField = fieldOrNull(config, "enableRendering");
        } catch (Throwable ignored) {
            configField = null;
            distanceField = null;
        }
    }

    /** Макс. дистанция рендера дальних призраков в блоках; 0 — не рисовать вовсе. */
    public static int distantEntityRenderDistance() {
        if (!initialized) init();
        if (!voxyLoaded || configField == null || distanceField == null) return 0;
        try {
            Object config = configField.get(null);
            if (config == null) return 0;
            if (!readBool(enabledField, config) || !readBool(enableRenderingField, config)) return 0;
            return distanceField.getInt(config);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static Field fieldOrNull(Class<?> owner, String name) {
        try {
            return owner.getField(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean readBool(Field field, Object instance) {
        if (field == null) return true;
        try {
            return field.getBoolean(instance);
        } catch (Throwable ignored) {
            return true;
        }
    }
}
