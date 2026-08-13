package ru.liko.pjmbasemod.common.kit;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Запись выбираемого снаряжения в пуле слота кита: броня, предмет curios-слота
 * или классовый предмет специалиста.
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
 * @param ammoCount    запас боеприпасов для оружия SuperbWarfare
 * @param ammo         белый список типов боеприпаса со своим {@code minRank} у каждого —
 *                     ровно как обвесы у ствола, поэтому запись та же ({@link KitAttachment}).
 *                     Пустой список — выбора нет, выдаётся тип, выбранный у самого оружия.
 * @param nbt          SNBT патча компонентов ({@link KitItemNbt}); пусто — предмет по умолчанию
 */
public record KitGearItem(String id, String itemId, String displayName, String minRank,
                          List<String> allowedTeams, String permission, int ammoCount,
                          List<KitAttachment> ammo, String nbt) {

    public static final int MAX_AMMO = 4096;

    public KitGearItem {
        id = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        itemId = itemId == null ? "" : itemId.trim().toLowerCase(Locale.ROOT);
        displayName = displayName == null ? "" : displayName.trim();
        minRank = minRank == null ? "" : minRank.trim().toLowerCase(Locale.ROOT);
        permission = KitPermission.normalize(permission);
        ammoCount = Math.max(0, Math.min(MAX_AMMO, ammoCount));
        nbt = nbt == null ? "" : nbt.trim();

        List<String> teams = new ArrayList<>();
        if (allowedTeams != null) {
            for (String team : allowedTeams) {
                if (team == null || team.isBlank()) continue;
                teams.add(team.trim().toLowerCase(Locale.ROOT));
            }
        }
        allowedTeams = List.copyOf(teams);

        List<KitAttachment> options = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (ammo != null) {
            for (KitAttachment option : ammo) {
                if (option == null || !option.isValid() || !seen.add(option.id())) continue;
                options.add(option);
            }
        }
        ammo = List.copyOf(options);
    }

    /** Совместимость старых вызовов и конфигов без NBT. */
    public KitGearItem(String id, String itemId, String displayName, String minRank,
                       List<String> allowedTeams, String permission, int ammoCount,
                       List<KitAttachment> ammo) {
        this(id, itemId, displayName, minRank, allowedTeams, permission, ammoCount, ammo, "");
    }

    /** Совместимость старых вызовов и конфигов без белого списка боеприпасов. */
    public KitGearItem(String id, String itemId, String displayName, String minRank,
                       List<String> allowedTeams, String permission, int ammoCount) {
        this(id, itemId, displayName, minRank, allowedTeams, permission, ammoCount, List.of());
    }

    /** Совместимость старых вызовов и конфигов без донат-ограничения. */
    public KitGearItem(String id, String itemId, String displayName, String minRank,
                       List<String> allowedTeams, String permission) {
        this(id, itemId, displayName, minRank, allowedTeams, permission, 0, List.of());
    }

    /** Совместимость старых вызовов и конфигов без донат-ограничения и боезапаса. */
    public KitGearItem(String id, String itemId, String displayName, String minRank,
                       List<String> allowedTeams) {
        this(id, itemId, displayName, minRank, allowedTeams, "", 0, List.of());
    }

    /** Разрешённый тип боеприпаса по registry-id; {@code null} — не разрешён. */
    public KitAttachment ammoOption(String itemId) {
        if (itemId == null) return null;
        String needle = itemId.trim().toLowerCase(Locale.ROOT);
        for (KitAttachment option : ammo) {
            if (option.id().equals(needle)) return option;
        }
        return null;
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
