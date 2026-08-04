package ru.liko.pjmbasemod.common.kit;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket;
import ru.liko.pjmbasemod.common.network.packet.KitAdminSyncPacket;
import ru.liko.pjmbasemod.common.rank.RankDefinition;
import ru.liko.pjmbasemod.common.rank.RankRegistry;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Применение действий редактора китов. Каждое действие правит {@link KitConfig},
 * немедленно пишет файл и отвечает свежим снапшотом.
 */
public final class KitAdminService {

    private KitAdminService() {}

    public static void handle(ServerPlayer player, KitAdminActionPacket packet) {
        if (player == null || packet == null) return;
        if (!KitPermissions.can(player, KitPermissions.ADMIN)) {
            player.displayClientMessage(Component.translatable("gui.pjmbasemod.kit.denied.generic"), true);
            return;
        }

        String roleId = packet.roleId().isBlank() ? CombatRole.DEFAULT.id() : packet.roleId();
        // OPEN/SELECT_ROLE/SELECT_WEAPON конфиг не правят и выбор задают явно (у первых двух
        // weaponId пуст — выбор упадёт на последнюю запись пула).
        String selected = switch (packet.action()) {
            case OPEN, SELECT_ROLE, SELECT_WEAPON -> packet.weaponId();
            default -> apply(player, packet, roleId);
        };
        PjmNetworking.sendToPlayer(player,
                new KitAdminSyncPacket(buildSnapshot(roleId, packet.slot(), selected)));
    }

    /** Применяет действие и возвращает id записи, которая должна остаться выбранной. */
    private static String apply(ServerPlayer player, KitAdminActionPacket packet, String roleId) {
        KitConfig config = KitRegistry.get().config();
        Map<String, KitDefinition> kits = new LinkedHashMap<>(config.kits());
        KitDefinition kit = kits.getOrDefault(roleId, KitDefinition.empty(roleId));

        List<KitWeapon> pool = new ArrayList<>(kit.pool(packet.slot()));
        int index = indexOf(pool, packet.weaponId());
        // Цель действия (weaponId) и текущий выбор админа (selectedId) — разные записи:
        // кнопки ↑/↓/✕ действуют на свою строку списка, а выбранной остаётся прежняя.
        String selected = packet.selectedId();

        switch (packet.action()) {
            case ADD_WEAPON -> {
                KitWeapon added = new KitWeapon(nextFreeId(pool), defaultGunId(), "", "", "",
                        2, List.of(), Map.of());
                pool.add(added);
                selected = added.id();
            }
            case REMOVE_WEAPON -> {
                if (index >= 0) {
                    boolean removingSelected = pool.get(index).id().equals(selected);
                    pool.remove(index);
                    // Удалили саму выбранную запись — выбор переезжает на соседнюю (следующую,
                    // а для последней — предыдущую), чтобы взгляд остался на том же месте списка.
                    if (removingSelected) {
                        selected = pool.isEmpty() ? "" : pool.get(Math.min(index, pool.size() - 1)).id();
                    }
                }
            }
            case MOVE_WEAPON -> {
                int target = index + packet.amount();
                if (index >= 0 && target >= 0 && target < pool.size()) {
                    pool.add(target, pool.remove(index));
                }
            }
            case SET_FIELD -> {
                if (index >= 0) {
                    if ("id".equals(packet.field())) {
                        String desired = packet.value().trim().toLowerCase(Locale.ROOT);
                        // Пустой id выбросит KitWeapon.isValid, занятый — dedupe в KitDefinition,
                        // и оба молча. Отказываем заранее, чтобы админ не потерял запись незаметно.
                        if (desired.isBlank()
                                || (!desired.equals(pool.get(index).id()) && indexOf(pool, desired) >= 0)) {
                            player.displayClientMessage(
                                    Component.translatable("gui.pjmbasemod.kit.admin.bad_id"), true);
                            return selected;
                        }
                        // Переименование двигает выбор, только если переименовали выбранную запись.
                        if (selected.equals(pool.get(index).id())) selected = desired;
                    }
                    pool.set(index, withField(pool.get(index), packet.field(), packet.value()));
                }
            }
            case CAPTURE_FROM_HAND -> {
                if (index >= 0) {
                    KitWeapon captured = captureFromHand(player, pool.get(index));
                    if (captured == null) {
                        player.displayClientMessage(
                                Component.translatable("gui.pjmbasemod.kit.admin.no_gun_in_hand"), true);
                        return selected;
                    }
                    pool.set(index, captured);
                }
            }
            case TOGGLE_ATTACHMENT -> {
                if (index >= 0) pool.set(index, toggleAttachment(pool.get(index), packet.field(), packet.value()));
            }
            case SET_ATTACHMENT_RANK -> {
                if (index >= 0) pool.set(index, setAttachmentRank(pool.get(index), packet.field(), packet.value()));
            }
            default -> { return selected; }
        }

        boolean sidearm = "sidearm".equalsIgnoreCase(packet.slot());
        kits.put(roleId, new KitDefinition(roleId,
                sidearm ? kit.primary() : pool,
                sidearm ? pool : kit.sidearm(),
                kit.gear(),
                kit.fixed()));
        KitRegistry.get().applyAndSave(new KitConfig(config.schemaVersion(), kits));
        return selected;
    }

    private static int indexOf(List<KitWeapon> pool, String weaponId) {
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i).id().equals(weaponId.toLowerCase(Locale.ROOT))) return i;
        }
        return -1;
    }

    /** Свободный id вида {@code weapon1}: редактор не заставляет придумывать id вручную. */
    private static String nextFreeId(List<KitWeapon> pool) {
        for (int i = 1; i < 1000; i++) {
            String candidate = "weapon" + i;
            if (indexOf(pool, candidate) < 0) return candidate;
        }
        return "weapon";
    }

    /**
     * Ствол новой записи — первый из ганпака. Заглушка-константа пережила бы сохранение,
     * но {@code KitRegistry.filterByTacz} выбросил бы запись при следующей перезагрузке,
     * и правки админа пропали бы молча.
     */
    private static String defaultGunId() {
        List<String> guns = TaczCompat.allGunIds();
        return guns.isEmpty() ? "tacz:ak47" : guns.get(0);
    }

    private static KitWeapon withField(KitWeapon weapon, String field, String value) {
        return switch (field) {
            case "id" -> new KitWeapon(value, weapon.gunId(), weapon.displayName(), weapon.minRank(),
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), weapon.attachments());
            case "gunId" -> new KitWeapon(weapon.id(), value, weapon.displayName(), weapon.minRank(),
                    // Ствол сменился — прежний белый список обвесов к нему не относится.
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), Map.of());
            case "displayName" -> new KitWeapon(weapon.id(), weapon.gunId(), value, weapon.minRank(),
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), weapon.attachments());
            case "minRank" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), value,
                    weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), weapon.attachments());
            case "fireMode" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), value, weapon.magazines(), weapon.allowedTeams(), weapon.attachments());
            case "magazines" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), parseInt(value), weapon.allowedTeams(),
                    weapon.attachments());
            case "teams" -> new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), weapon.magazines(), toggleTeam(weapon, value),
                    weapon.attachments());
            default -> weapon;
        };
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static List<String> toggleTeam(KitWeapon weapon, String teamId) {
        List<String> teams = new ArrayList<>(weapon.allowedTeams());
        String key = teamId.toLowerCase(Locale.ROOT);
        if (!teams.remove(key)) teams.add(key);
        return teams;
    }

    /** Забирает ствол из руки со всеми надетыми обвесами. {@code null} — в руке не ствол. */
    private static KitWeapon captureFromHand(ServerPlayer player, KitWeapon weapon) {
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        TaczCompat.CapturedGun captured = TaczCompat.captureGun(held);
        if (captured == null) return null;

        Map<String, List<KitAttachment>> attachments = new LinkedHashMap<>();
        captured.attachments().forEach((slot, attachmentId) ->
                attachments.put(slot, List.of(new KitAttachment(attachmentId, "", ""))));

        return new KitWeapon(weapon.id(), captured.gunId(), weapon.displayName(), weapon.minRank(),
                captured.fireMode() == null ? "" : captured.fireMode(),
                weapon.magazines(), weapon.allowedTeams(), attachments);
    }

    private static KitWeapon toggleAttachment(KitWeapon weapon, String attachSlot, String attachmentId) {
        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>(weapon.attachments());
        List<KitAttachment> list = new ArrayList<>(slots.getOrDefault(attachSlot, List.of()));
        boolean removed = list.removeIf(a -> a.id().equalsIgnoreCase(attachmentId));
        if (!removed) list.add(new KitAttachment(attachmentId, "", ""));
        if (list.isEmpty()) slots.remove(attachSlot); else slots.put(attachSlot, list);
        return new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), weapon.minRank(),
                weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), slots);
    }

    private static KitWeapon setAttachmentRank(KitWeapon weapon, String attachmentId, String rankId) {
        Map<String, List<KitAttachment>> slots = new LinkedHashMap<>();
        weapon.attachments().forEach((slot, list) -> {
            List<KitAttachment> updated = new ArrayList<>();
            for (KitAttachment attachment : list) {
                updated.add(attachment.id().equalsIgnoreCase(attachmentId)
                        ? new KitAttachment(attachment.id(), attachment.displayName(), rankId)
                        : attachment);
            }
            slots.put(slot, updated);
        });
        return new KitWeapon(weapon.id(), weapon.gunId(), weapon.displayName(), weapon.minRank(),
                weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(), slots);
    }

    /** Снимок редактора: записи роли плюс справочники для выпадашек. */
    public static KitAdminSnapshot buildSnapshot(String roleId, String slot, String weaponId) {
        KitDefinition kit = KitRegistry.get().kit(roleId);
        boolean sidearm = "sidearm".equalsIgnoreCase(slot);
        String selectedId = resolveSelected(sidearm ? kit.sidearm() : kit.primary(), weaponId);

        List<String> roles = new ArrayList<>();
        for (CombatRole role : CombatRole.values()) roles.add(role.id());

        List<String> ranks = new ArrayList<>();
        for (RankDefinition rank : RankRegistry.get().config().ranks()) ranks.add(rank.id());

        List<String> teams = new ArrayList<>();
        for (Config.ConfiguredTeam team : Teams.all()) teams.add(team.id());

        return new KitAdminSnapshot(roleId, sidearm ? "sidearm" : "primary", selectedId, roles,
                rows(kit.primary(), sidearm ? "" : selectedId),
                rows(kit.sidearm(), sidearm ? selectedId : ""),
                TaczCompat.allGunIds(), ranks, teams);
    }

    /**
     * Выбранная запись: по id, иначе последняя в пуле (клиент после добавления и удаления
     * не знает id новой записи). Правило живёт только здесь — клиент читает готовый
     * {@code selectedId} из снимка и своего варианта не считает.
     */
    private static String resolveSelected(List<KitWeapon> pool, String weaponId) {
        if (pool.isEmpty()) return "";
        int index = indexOf(pool, weaponId);
        return index >= 0 ? pool.get(index).id() : pool.get(pool.size() - 1).id();
    }

    /**
     * Строки пула. Кандидаты обвесов собираются только для {@code expandId}: редактор рисует
     * обвесы одной выбранной записи, а перебор всего ганпака на каждую запись пула раздувал бы
     * пакет до мегабайтов на каждый клик.
     */
    private static List<KitAdminSnapshot.WeaponRow> rows(List<KitWeapon> pool, String expandId) {
        List<KitAdminSnapshot.WeaponRow> rows = new ArrayList<>();
        for (KitWeapon weapon : pool) {
            rows.add(new KitAdminSnapshot.WeaponRow(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), weapon.magazines(), weapon.allowedTeams(),
                    weapon.id().equals(expandId) ? candidates(weapon) : Map.of()));
        }
        return rows;
    }

    /** Совместимые с этим стволом обвесы по слотам: админ отмечает галочками, а не вбивает id. */
    private static Map<String, List<KitAdminSnapshot.AttachmentRow>> candidates(KitWeapon weapon) {
        Map<String, List<KitAdminSnapshot.AttachmentRow>> attachments = new LinkedHashMap<>();
        for (String slot : TaczCompat.attachmentSlots(weapon.gunId())) {
            List<KitAdminSnapshot.AttachmentRow> candidates = new ArrayList<>();
            for (String attachmentId : TaczCompat.allAttachmentIds()) {
                // attachmentFits — совместимость «ствол↔обвес», слота она не знает. Без сверки
                // типа самого обвеса каждая строка получала бы один и тот же полный список,
                // и глушитель можно было бы отметить в строке прицела.
                if (!slot.equalsIgnoreCase(TaczCompat.attachmentType(attachmentId))) continue;
                if (!TaczCompat.attachmentFits(weapon.gunId(), attachmentId)) continue;
                KitAttachment allowed = weapon.attachment(slot, attachmentId);
                candidates.add(new KitAdminSnapshot.AttachmentRow(attachmentId,
                        allowed != null, allowed == null ? "" : allowed.minRank()));
            }
            if (!candidates.isEmpty()) attachments.put(slot, candidates);
        }
        return attachments;
    }
}
