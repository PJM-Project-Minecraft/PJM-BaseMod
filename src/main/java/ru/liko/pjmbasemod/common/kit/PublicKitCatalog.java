package ru.liko.pjmbasemod.common.kit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import ru.liko.pjmbasemod.common.compat.TaczCompat;
import ru.liko.pjmbasemod.common.role.CombatRole;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Публичный, лишённый NBT и permission-нод снимок китов для витрины сайта. */
public record PublicKitCatalog(int schemaVersion, List<RoleKit> kits) {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    public record RoleKit(String roleId, String displayName, List<Weapon> primary,
                          List<Weapon> sidearm, List<GearSlot> gear, List<FixedItem> fixed) {}
    public record Weapon(String id, String gunId, String name, String minRank,
                         List<String> allowedTeams, boolean restricted, int magazines,
                         String ammoId, List<AttachmentSlot> attachments) {}
    public record AttachmentSlot(String slot, List<Option> options) {}
    public record GearSlot(String slot, List<GearItem> options) {}
    public record GearItem(String id, String itemId, String name, String minRank,
                           List<String> allowedTeams, boolean restricted, int ammoCount,
                           List<Option> ammoOptions) {}
    public record Option(String id, String name, String minRank, boolean restricted) {}
    public record FixedItem(String id, String itemId, String name, int count) {}

    public static PublicKitCatalog from(KitConfig config) {
        return from(config, TaczCompat::ammoId);
    }

    static PublicKitCatalog from(KitConfig config, Function<String, String> ammoIdResolver) {
        List<RoleKit> roles = new ArrayList<>();
        config.kits().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            KitDefinition kit = entry.getValue();
            List<GearSlot> gear = kit.gear().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(slot -> new GearSlot(slot.getKey(), slot.getValue().stream()
                            .map(PublicKitCatalog::gear).toList()))
                    .toList();
            roles.add(new RoleKit(entry.getKey(), fallback(
                    CombatRole.displayNameFor(entry.getKey()), entry.getKey()),
                    kit.primary().stream().map(weapon -> weapon(weapon, ammoIdResolver)).toList(),
                    kit.sidearm().stream().map(weapon -> weapon(weapon, ammoIdResolver)).toList(),
                    gear,
                    kit.fixed().stream().map(item -> new FixedItem(item.id(), item.itemId(),
                            item.itemId(), item.count())).toList()));
        });
        return new PublicKitCatalog(1, List.copyOf(roles));
    }

    private static Weapon weapon(KitWeapon weapon, Function<String, String> ammoIdResolver) {
        List<AttachmentSlot> attachments = weapon.attachments().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new AttachmentSlot(entry.getKey(), entry.getValue().stream()
                        .map(PublicKitCatalog::option).toList()))
                .toList();
        return new Weapon(weapon.id(), weapon.gunId(),
                fallback(weapon.displayName(), weapon.gunId()), weapon.minRank(),
                weapon.allowedTeams(), !weapon.permission().isBlank(), weapon.magazines(),
                ammoIdResolver.apply(weapon.gunId()), attachments);
    }

    private static GearItem gear(KitGearItem item) {
        return new GearItem(item.id(), item.itemId(), fallback(item.displayName(), item.itemId()),
                item.minRank(), item.allowedTeams(), !item.permission().isBlank(), item.ammoCount(),
                item.ammo().stream().map(PublicKitCatalog::option).toList());
    }

    private static Option option(KitAttachment option) {
        return new Option(option.id(), fallback(option.displayName(), option.id()), option.minRank(),
                !option.permission().isBlank());
    }

    private static String fallback(String displayName, String id) {
        return displayName == null || displayName.isBlank() ? id : displayName;
    }

    public String toJson() {
        return GSON.toJson(this);
    }
}
