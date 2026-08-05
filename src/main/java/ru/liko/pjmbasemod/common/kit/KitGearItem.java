package ru.liko.pjmbasemod.common.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Запись снаряжения в пуле слота кита: броня или предмет curios-слота.
 *
 * <p>В отличие от {@link KitWeapon} — без обвесов, режима огня и магазинов: у снаряжения
 * их попросту нет.</p>
 *
 * @param id           уникальный внутри слота id записи (ссылка из {@link Loadout})
 * @param itemId       registry-id предмета (ванильный или из другого мода)
 * @param displayName  отображаемое имя; пусто — берётся у самого предмета на клиенте
 * @param minRank      минимальное звание; пусто — без ограничения
 * @param allowedTeams id фракций, которым доступна запись; пусто — всем
 * @param permission   ключ донат-доступа; пусто — отдельный permission не нужен
 */
public record KitGearItem(String id, String itemId, String displayName, String minRank,
                          List<String> allowedTeams, String permission) {

    public KitGearItem {
        id = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        itemId = itemId == null ? "" : itemId.trim().toLowerCase(Locale.ROOT);
        displayName = displayName == null ? "" : displayName.trim();
        minRank = minRank == null ? "" : minRank.trim().toLowerCase(Locale.ROOT);
        permission = KitPermission.normalize(permission);

        List<String> teams = new ArrayList<>();
        if (allowedTeams != null) {
            for (String team : allowedTeams) {
                if (team == null || team.isBlank()) continue;
                teams.add(team.trim().toLowerCase(Locale.ROOT));
            }
        }
        allowedTeams = List.copyOf(teams);
    }

    /** Совместимость старых вызовов и конфигов без донат-ограничения. */
    public KitGearItem(String id, String itemId, String displayName, String minRank,
                       List<String> allowedTeams) {
        this(id, itemId, displayName, minRank, allowedTeams, "");
    }

    public boolean isValid() {
        return !id.isBlank() && !itemId.isBlank();
    }

    /** Разрешена ли запись этой фракции. Пустой список команд — всем. */
    public boolean allowsTeam(String teamId) {
        if (allowedTeams.isEmpty()) return true;
        return teamId != null && allowedTeams.contains(teamId.toLowerCase(Locale.ROOT));
    }
}
