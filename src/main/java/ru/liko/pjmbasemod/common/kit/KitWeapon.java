package ru.liko.pjmbasemod.common.kit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Запись оружия в пуле слота кита.
 *
 * @param id           уникальный внутри слота id записи (ссылка из {@link Loadout})
 * @param gunId        TACZ-id ствола, напр. {@code tacz:svd}
 * @param displayName  отображаемое имя; пусто — берётся у TACZ на клиенте
 * @param minRank      минимальное звание; пусто — без ограничения
 * @param fireMode     режим огня (AUTO/SEMI/BURST); пусто — дефолт ствола
 * @param magazines    число ЗАПАСНЫХ магазинов (сам ствол выдаётся полным)
 * @param allowedTeams id фракций, которым доступна запись; пусто — всем
 * @param attachments  белый список обвесов: слот TACZ → список разрешённых
 * @param permission   ключ донат-доступа; пусто — отдельный permission не нужен
 */
public record KitWeapon(String id, String gunId, String displayName, String minRank,
                        String fireMode, int magazines, List<String> allowedTeams,
                        Map<String, List<KitAttachment>> attachments, String permission) {

    /** Верхняя граница запасных магазинов: больше просто не влезет в инвентарь. */
    public static final int MAX_MAGAZINES = 16;

    public KitWeapon {
        id = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        gunId = gunId == null ? "" : gunId.trim().toLowerCase(Locale.ROOT);
        displayName = displayName == null ? "" : displayName.trim();
        minRank = minRank == null ? "" : minRank.trim().toLowerCase(Locale.ROOT);
        fireMode = fireMode == null ? "" : fireMode.trim().toUpperCase(Locale.ROOT);
        permission = KitPermission.normalize(permission);
        magazines = Math.max(0, Math.min(MAX_MAGAZINES, magazines));

        List<String> teams = new ArrayList<>();
        if (allowedTeams != null) {
            for (String team : allowedTeams) {
                if (team == null || team.isBlank()) continue;
                teams.add(team.trim().toLowerCase(Locale.ROOT));
            }
        }
        allowedTeams = List.copyOf(teams);

        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>();
        if (attachments != null) {
            attachments.forEach((slot, list) -> {
                if (slot == null || slot.isBlank() || list == null) return;
                List<KitAttachment> valid = new ArrayList<>();
                for (KitAttachment attachment : list) {
                    if (attachment != null && attachment.isValid()) valid.add(attachment);
                }
                if (!valid.isEmpty()) slots.put(slot.trim().toLowerCase(Locale.ROOT), List.copyOf(valid));
            });
        }
        attachments = Map.copyOf(slots);
    }

    /** Совместимость старых вызовов и конфигов без донат-ограничения. */
    public KitWeapon(String id, String gunId, String displayName, String minRank,
                     String fireMode, int magazines, List<String> allowedTeams,
                     Map<String, List<KitAttachment>> attachments) {
        this(id, gunId, displayName, minRank, fireMode, magazines, allowedTeams, attachments, "");
    }

    public boolean isValid() {
        return !id.isBlank() && !gunId.isBlank();
    }

    /** Разрешена ли запись этой фракции. Пустой список команд — всем. */
    public boolean allowsTeam(String teamId) {
        if (allowedTeams.isEmpty()) return true;
        return teamId != null && allowedTeams.contains(teamId.toLowerCase(Locale.ROOT));
    }

    /** Разрешён ли обвес в этом слоте; {@code null} — не разрешён. */
    public KitAttachment attachment(String slot, String attachmentId) {
        List<KitAttachment> list = attachments.get(slot == null ? "" : slot.toLowerCase(Locale.ROOT));
        if (list == null || attachmentId == null) return null;
        String needle = attachmentId.toLowerCase(Locale.ROOT);
        for (KitAttachment attachment : list) {
            if (attachment.id().equals(needle)) return attachment;
        }
        return null;
    }
}
