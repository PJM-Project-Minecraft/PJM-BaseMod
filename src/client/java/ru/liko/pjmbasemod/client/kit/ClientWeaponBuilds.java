package ru.liko.pjmbasemod.client.kit;

import net.neoforged.fml.loading.FMLPaths;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.kit.KitSnapshot;
import ru.liko.pjmbasemod.common.kit.Loadout;
import ru.liko.pjmbasemod.common.kit.WeaponBuildShareCode;
import ru.liko.pjmbasemod.common.kit.WeaponBuildStore;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Клиентский модуль индивидуальных сборок оружия.
 *
 * <p>Внешний seam намеренно узкий: экран передаёт только событие пользователя, а модуль
 * сам знает ключ {@code игрок + класс + gunId}, JSON-путь, правила восстановления,
 * фильтрацию недоступных обвесов и формат кода обмена.</p>
 */
public final class ClientWeaponBuilds {

    private static final WeaponBuildStore STORE = new WeaponBuildStore(
            FMLPaths.CONFIGDIR.get().resolve(Pjmbasemod.MODID)
                    .resolve("client").resolve("weapon_builds.json"));
    private static boolean loaded;

    private ClientWeaponBuilds() {}

    public enum ImportStatus {
        OK,
        INVALID_CODE,
        WRONG_CLASS,
        WRONG_WEAPON
    }

    public record ImportResult(ImportStatus status, Loadout loadout, int accepted, int total) {
        public boolean success() {
            return status == ImportStatus.OK;
        }
    }

    /**
     * Сервер остаётся источником выбора ствола/снаряжения, но карта его обвесов заменяется
     * локальной сборкой этого класса. Первая встреченная серверная сборка становится
     * начальной клиентской записью, поэтому существующий выбор игрока не теряется.
     */
    public static Loadout applySnapshot(UUID playerId, String nick, KitSnapshot snapshot) {
        if (snapshot == null || playerId == null) return snapshot == null
                ? Loadout.empty() : snapshot.current();
        ensureLoaded();
        Loadout result = snapshot.current();
        boolean seeded = false;
        for (String slot : List.of("primary", "sidearm")) {
            KitSnapshot.WeaponView weapon = selected(snapshot, result, slot);
            if (weapon == null) continue;
            Optional<Map<String, String>> saved = STORE.find(playerId, snapshot.roleId(), weapon.gunId());
            Map<String, String> build;
            if (saved.isPresent()) {
                build = allowed(saved.get(), weapon);
            } else {
                build = allowed(result.attachments(slot), weapon);
                STORE.put(playerId, nick, snapshot.roleId(), weapon.gunId(), build);
                seeded = true;
            }
            result = result.withAttachments(slot, build);
        }
        if (seeded) STORE.saveIfDirty();
        return result;
    }

    /** Выбирает ствол и восстанавливает его собственную сборку внутри текущего класса. */
    public static Loadout selectWeapon(UUID playerId, String nick, String roleId,
                                       Loadout current, String slot, KitSnapshot.WeaponView weapon) {
        if (current == null || weapon == null) return current == null ? Loadout.empty() : current;
        ensureLoaded();
        Optional<Map<String, String>> saved = STORE.find(playerId, roleId, weapon.gunId());
        Map<String, String> build = saved.map(value -> allowed(value, weapon)).orElseGet(Map::of);
        if (saved.isEmpty()) {
            STORE.put(playerId, nick, roleId, weapon.gunId(), build);
            STORE.saveIfDirty();
        }
        return current.withWeapon(slot, weapon.id()).withAttachments(slot, build);
    }

    /** Меняет один обвес, обновляет черновик и сразу пишет полную сборку этого ствола. */
    public static Loadout setAttachment(UUID playerId, String nick, String roleId,
                                        Loadout current, String weaponSlot,
                                        KitSnapshot.WeaponView weapon,
                                        String attachmentSlot, String attachmentId) {
        if (current == null || weapon == null) return current == null ? Loadout.empty() : current;
        ensureLoaded();
        Loadout updated = current.withAttachment(weaponSlot, attachmentSlot, attachmentId);
        Map<String, String> stored = new LinkedHashMap<>(STORE.find(
                playerId, roleId, weapon.gunId()).orElse(current.attachments(weaponSlot)));
        String slot = normalize(attachmentSlot);
        String id = normalize(attachmentId);
        if (!slot.isEmpty()) {
            if (id.isEmpty()) stored.remove(slot); else stored.put(slot, id);
        }
        STORE.put(playerId, nick, roleId, weapon.gunId(), stored);
        STORE.saveIfDirty();
        return updated;
    }

    /** Сохраняет текущую сборку и возвращает переносимый код без UUID владельца. */
    public static String exportCode(UUID playerId, String nick, String roleId,
                                    Loadout current, String weaponSlot,
                                    KitSnapshot.WeaponView weapon) {
        if (current == null || weapon == null) return "";
        ensureLoaded();
        Map<String, String> build = allowed(current.attachments(weaponSlot), weapon);
        STORE.put(playerId, nick, roleId, weapon.gunId(), build);
        STORE.saveIfDirty();
        return WeaponBuildShareCode.encode(roleId, weapon.gunId(), build);
    }

    /** Импортирует код только в совпадающий класс и ствол, фильтруя текущие ограничения. */
    public static ImportResult importCode(UUID playerId, String nick, String roleId,
                                          Loadout current, String weaponSlot,
                                          KitSnapshot.WeaponView weapon, String code) {
        if (current == null || weapon == null) {
            return new ImportResult(ImportStatus.INVALID_CODE,
                    current == null ? Loadout.empty() : current, 0, 0);
        }
        Optional<WeaponBuildShareCode.Build> decoded = WeaponBuildShareCode.decode(code);
        if (decoded.isEmpty()) {
            return new ImportResult(ImportStatus.INVALID_CODE, current, 0, 0);
        }
        WeaponBuildShareCode.Build shared = decoded.get();
        if (!normalize(roleId).equals(shared.roleId())) {
            return new ImportResult(ImportStatus.WRONG_CLASS, current, 0, shared.attachments().size());
        }
        if (!normalize(weapon.gunId()).equals(shared.gunId())) {
            return new ImportResult(ImportStatus.WRONG_WEAPON, current, 0, shared.attachments().size());
        }
        ensureLoaded();
        Map<String, String> accepted = allowed(shared.attachments(), weapon);
        Loadout updated = current.withAttachments(weaponSlot, accepted);
        STORE.put(playerId, nick, roleId, weapon.gunId(), accepted);
        STORE.saveIfDirty();
        return new ImportResult(ImportStatus.OK, updated, accepted.size(), shared.attachments().size());
    }

    private static void ensureLoaded() {
        if (loaded) return;
        STORE.load();
        loaded = true;
    }

    private static KitSnapshot.WeaponView selected(KitSnapshot snapshot, Loadout loadout, String slot) {
        String id = loadout.weaponId(slot);
        for (KitSnapshot.WeaponView weapon : snapshot.pool(slot)) {
            if (weapon.id().equals(id)) return weapon;
        }
        return null;
    }

    /** Оставляет только существующие и доступные сейчас варианты из серверного снимка. */
    private static Map<String, String> allowed(Map<String, String> build,
                                               KitSnapshot.WeaponView weapon) {
        Map<String, String> result = new LinkedHashMap<>();
        if (build == null) return Map.of();
        build.forEach((rawSlot, rawId) -> {
            String slot = normalize(rawSlot);
            String id = normalize(rawId);
            List<KitSnapshot.AttachmentView> candidates = weapon.attachments().get(slot);
            if (candidates == null) return;
            for (KitSnapshot.AttachmentView candidate : candidates) {
                if (!candidate.locked() && candidate.id().equalsIgnoreCase(id)) {
                    result.put(slot, candidate.id());
                    return;
                }
            }
        });
        return Map.copyOf(result);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
