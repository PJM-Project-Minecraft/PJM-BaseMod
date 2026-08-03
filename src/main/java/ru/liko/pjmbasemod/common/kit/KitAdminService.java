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
        if (packet.action() != KitAdminActionPacket.Action.OPEN
                && packet.action() != KitAdminActionPacket.Action.SELECT_ROLE) {
            apply(player, packet, roleId);
        }
        PjmNetworking.sendToPlayer(player, new KitAdminSyncPacket(buildSnapshot(player, roleId)));
    }

    private static void apply(ServerPlayer player, KitAdminActionPacket packet, String roleId) {
        KitConfig config = KitRegistry.get().config();
        Map<String, KitDefinition> kits = new LinkedHashMap<>(config.kits());
        KitDefinition kit = kits.getOrDefault(roleId, KitDefinition.empty(roleId));

        List<KitWeapon> pool = new ArrayList<>(kit.pool(packet.slot()));
        int index = indexOf(pool, packet.weaponId());

        switch (packet.action()) {
            case ADD_WEAPON -> pool.add(new KitWeapon(nextFreeId(pool), defaultGunId(), "", "", "",
                    2, List.of(), Map.of()));
            case REMOVE_WEAPON -> {
                if (index >= 0) pool.remove(index);
            }
            case MOVE_WEAPON -> {
                int target = index + packet.amount();
                if (index >= 0 && target >= 0 && target < pool.size()) {
                    pool.add(target, pool.remove(index));
                }
            }
            case SET_FIELD -> {
                if (index >= 0) pool.set(index, withField(pool.get(index), packet.field(), packet.value()));
            }
            case CAPTURE_FROM_HAND -> {
                if (index >= 0) {
                    KitWeapon captured = captureFromHand(player, pool.get(index));
                    if (captured == null) {
                        player.displayClientMessage(
                                Component.translatable("gui.pjmbasemod.kit.admin.no_gun_in_hand"), true);
                        return;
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
            default -> { return; }
        }

        boolean sidearm = "sidearm".equalsIgnoreCase(packet.slot());
        kits.put(roleId, new KitDefinition(roleId,
                sidearm ? kit.primary() : pool,
                sidearm ? pool : kit.sidearm(),
                kit.fixed()));
        KitRegistry.get().applyAndSave(new KitConfig(config.schemaVersion(), kits));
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
    public static KitAdminSnapshot buildSnapshot(ServerPlayer player, String roleId) {
        KitDefinition kit = KitRegistry.get().kit(roleId);

        List<String> roles = new ArrayList<>();
        for (CombatRole role : CombatRole.values()) roles.add(role.id());

        List<String> ranks = new ArrayList<>();
        for (RankDefinition rank : RankRegistry.get().config().ranks()) ranks.add(rank.id());

        List<String> teams = new ArrayList<>();
        for (Config.ConfiguredTeam team : Teams.all()) teams.add(team.id());

        return new KitAdminSnapshot(roleId, roles,
                rows(kit.primary()), rows(kit.sidearm()),
                TaczCompat.allGunIds(), ranks, teams);
    }

    private static List<KitAdminSnapshot.WeaponRow> rows(List<KitWeapon> pool) {
        List<KitAdminSnapshot.WeaponRow> rows = new ArrayList<>();
        for (KitWeapon weapon : pool) {
            Map<String, List<KitAdminSnapshot.AttachmentRow>> attachments = new LinkedHashMap<>();
            // Кандидаты берутся у TACZ: админ отмечает галочками, а не вбивает id руками.
            for (String slot : TaczCompat.attachmentSlots(weapon.gunId())) {
                List<KitAdminSnapshot.AttachmentRow> candidates = new ArrayList<>();
                for (String attachmentId : TaczCompat.allAttachmentIds()) {
                    if (!TaczCompat.attachmentFits(weapon.gunId(), attachmentId)) continue;
                    KitAttachment allowed = weapon.attachment(slot, attachmentId);
                    candidates.add(new KitAdminSnapshot.AttachmentRow(attachmentId,
                            allowed != null, allowed == null ? "" : allowed.minRank()));
                }
                if (!candidates.isEmpty()) attachments.put(slot, candidates);
            }
            rows.add(new KitAdminSnapshot.WeaponRow(weapon.id(), weapon.gunId(), weapon.displayName(),
                    weapon.minRank(), weapon.fireMode(), weapon.magazines(),
                    weapon.allowedTeams(), attachments));
        }
        return rows;
    }
}
