package ru.liko.pjmbasemod.common.visual;

/** Чистые правила миграции и идемпотентного изменения серверной настройки. */
final class WarVisualPersistence {

    private WarVisualPersistence() {}

    /** Отсутствующее поле — новый/старый мир, где эффект должен быть включён по умолчанию. */
    static boolean decode(Boolean stored) {
        return stored == null || stored;
    }

    static boolean changed(boolean current, boolean requested) {
        return current != requested;
    }
}
