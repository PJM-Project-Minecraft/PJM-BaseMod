package ru.liko.pjmbasemod.common.kit;

/**
 * Проверки доступа, которые нужны валидатору лоадаута. Вынесены в интерфейс, чтобы
 * {@link LoadoutValidator} не зависел от Minecraft и покрывался юнит-тестами: на сервере
 * реализация ходит в {@code RankService}, {@code Teams} и {@code TaczCompat}.
 */
public interface KitAccess {

    /** Проходит ли игрок по званию. Пустой id звания — ограничения нет. */
    boolean rankOk(String minRank);

    /** Доступна ли запись оружия фракции игрока. */
    boolean teamOk(KitWeapon weapon);

    /** Доступна ли запись снаряжения фракции игрока. */
    boolean teamOk(KitGearItem gear);

    /** Есть ли у игрока настраиваемый донат-доступ; пустой ключ доступен всем. */
    default boolean permissionOk(String permission) {
        return true;
    }

    /** Совместим ли обвес со стволом по данным ганпака. */
    boolean attachmentFits(String gunId, String attachmentId);
}
