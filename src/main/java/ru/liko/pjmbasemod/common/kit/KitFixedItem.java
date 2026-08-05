package ru.liko.pjmbasemod.common.kit;

import java.util.Locale;

/**
 * Невыбираемая часть кита: аптечка, еда, броня, инструмент роли.
 *
 * <p>Патроны сюда не пишутся никогда — они выводятся из {@link KitWeapon#magazines()}
 * и данных ствола, поэтому неверный калибр в конфиге невозможен по построению.</p>
 */
public record KitFixedItem(String id, String itemId, int count) {

    public KitFixedItem {
        id = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        itemId = itemId == null ? "" : itemId.trim().toLowerCase(Locale.ROOT);
        count = Math.max(1, Math.min(64, count == 0 ? 1 : count));
    }

    /** Старый JSON и вызовы без id: {@link KitDefinition} назначит его при нормализации. */
    public KitFixedItem(String itemId, int count) {
        this("", itemId, count);
    }

    public boolean isValid() {
        return !itemId.isBlank();
    }
}
