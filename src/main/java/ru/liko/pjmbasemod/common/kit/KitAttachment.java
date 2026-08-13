package ru.liko.pjmbasemod.common.kit;

/**
 * Обвес, разрешённый на конкретном стволе.
 *
 * @param id         TACZ-id обвеса, напр. {@code tacz:pso1}
 * @param displayName отображаемое имя; пусто — берётся у TACZ на клиенте
 * @param minRank    минимальное звание; пусто — без ограничения
 * @param permission ключ доступа ({@link KitPermission}); пусто — без ограничения
 */
public record KitAttachment(String id, String displayName, String minRank, String permission) {

    public KitAttachment {
        id = id == null ? "" : id.trim().toLowerCase(java.util.Locale.ROOT);
        displayName = displayName == null ? "" : displayName.trim();
        minRank = minRank == null ? "" : minRank.trim().toLowerCase(java.util.Locale.ROOT);
        permission = KitPermission.normalize(permission);
    }

    public KitAttachment(String id, String displayName, String minRank) {
        this(id, displayName, minRank, "");
    }

    public boolean isValid() {
        return !id.isBlank();
    }
}
