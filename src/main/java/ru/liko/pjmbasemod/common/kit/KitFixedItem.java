package ru.liko.pjmbasemod.common.kit;

import java.util.Locale;

/**
 * Невыбираемая часть кита: аптечка, еда, броня, инструмент роли.
 *
 * <p>Патроны сюда не пишутся никогда — они выводятся из {@link KitWeapon#magazines()}
 * и данных ствола, поэтому неверный калибр в конфиге невозможен по построению.</p>
 */
public record KitFixedItem(String itemId, int count) {

    public KitFixedItem {
        itemId = itemId == null ? "" : itemId.trim().toLowerCase(Locale.ROOT);
        count = Math.max(1, Math.min(64, count == 0 ? 1 : count));
    }

    public boolean isValid() {
        return !itemId.isBlank();
    }
}
