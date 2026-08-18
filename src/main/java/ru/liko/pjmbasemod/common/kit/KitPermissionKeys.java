package ru.liko.pjmbasemod.common.kit;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Собирает все ключи донат-доступов из конфигурации кита. */
final class KitPermissionKeys {

    private KitPermissionKeys() {}

    static Set<String> from(KitConfig source) {
        Set<String> keys = new LinkedHashSet<>();
        for (KitDefinition kit : source.kits().values()) {
            for (KitWeapon weapon : kit.primary()) addWeapon(keys, weapon);
            for (KitWeapon weapon : kit.sidearm()) addWeapon(keys, weapon);
            for (List<KitGearItem> pool : kit.gear().values()) {
                for (KitGearItem gear : pool) {
                    add(keys, gear.permission());
                    for (KitAttachment ammo : gear.ammo()) add(keys, ammo.permission());
                }
            }
        }
        return Set.copyOf(keys);
    }

    private static void addWeapon(Set<String> keys, KitWeapon weapon) {
        add(keys, weapon.permission());
        for (List<KitAttachment> attachments : weapon.attachments().values()) {
            for (KitAttachment attachment : attachments) add(keys, attachment.permission());
        }
    }

    private static void add(Set<String> keys, String permission) {
        String key = KitPermission.normalize(permission);
        if (!key.isBlank()) keys.add(key);
    }
}
