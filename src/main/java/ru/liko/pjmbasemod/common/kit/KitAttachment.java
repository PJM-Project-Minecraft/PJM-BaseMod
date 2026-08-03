package ru.liko.pjmbasemod.common.kit;

/**
 * Обвес, разрешённый на конкретном стволе.
 *
 * @param id         TACZ-id обвеса, напр. {@code tacz:pso1}
 * @param displayName отображаемое имя; пусто — берётся у TACZ на клиенте
 * @param minRank    минимальное звание; пусто — без ограничения
 */
public record KitAttachment(String id, String displayName, String minRank) {

    public KitAttachment {
        id = id == null ? "" : id.trim().toLowerCase(java.util.Locale.ROOT);
        displayName = displayName == null ? "" : displayName.trim();
        minRank = minRank == null ? "" : minRank.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public boolean isValid() {
        return !id.isBlank();
    }
}
