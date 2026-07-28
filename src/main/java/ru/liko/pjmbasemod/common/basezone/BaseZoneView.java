package ru.liko.pjmbasemod.common.basezone;

/**
 * Клиентский снимок зоны базы для карты (2D — без Y). {@code ownerColor} уже разрешён на сервере
 * (у клиента нет доступа к scoreboard-командам сервера через {@code Teams}).
 * {@code name} — внутреннее имя зоны (ключ для {@code /pjm basezone} и привязки точки захвата),
 * {@code displayName} — то, что видит игрок.
 */
public record BaseZoneView(
        String name,
        String displayName,
        String dimension,
        String owner,
        int ownerColor,
        int minX,
        int minZ,
        int maxX,
        int maxZ
) {}
