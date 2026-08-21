package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadoutValidationTest {

    /** Доступ, у которого разрешено всё, кроме перечисленных званий и фракций. */
    private static KitAccess access(Set<String> deniedRanks, Set<String> deniedTeams) {
        return access(deniedRanks, deniedTeams, Set.of());
    }

    private static KitAccess access(Set<String> deniedRanks, Set<String> deniedTeams,
                                    Set<String> deniedPermissions) {
        return new KitAccess() {
            @Override public boolean rankOk(String minRank) {
                return minRank == null || minRank.isBlank() || !deniedRanks.contains(minRank);
            }
            @Override public boolean teamOk(KitWeapon weapon) {
                return weapon.allowedTeams().stream().noneMatch(deniedTeams::contains);
            }
            @Override public boolean teamOk(KitGearItem gear) {
                return gear.allowedTeams().stream().noneMatch(deniedTeams::contains);
            }
            @Override public boolean attachmentFits(String gunId, String attachmentId) {
                return true;
            }
            @Override public boolean permissionOk(String permission) {
                return permission == null || permission.isBlank() || !deniedPermissions.contains(permission);
            }
        };
    }

    private static KitAccess allowAll() {
        return access(Set.of(), Set.of());
    }

    private static KitWeapon weapon(String id, String minRank) {
        return new KitWeapon(id, "tacz:" + id, "", minRank, "", 2, List.of(), Map.of());
    }

    private static KitGearItem gear(String id, String minRank) {
        return new KitGearItem(id, "warbornrenewed:" + id, "", minRank, List.of());
    }

    private static KitDefinition kit(List<KitWeapon> primary, List<KitWeapon> sidearm) {
        return new KitDefinition("sniper", primary, sidearm, Map.of(), List.of());
    }

    private static KitDefinition kitWithGear(Map<String, List<KitGearItem>> gear) {
        return new KitDefinition("sniper", List.of(), List.of(), gear, List.of());
    }

    @Test
    void keepsValidSavedChoice() {
        KitDefinition definition = kit(List.of(weapon("svd", ""), weapon("m24", "")),
                                       List.of(weapon("pm", "")));
        Loadout saved = new Loadout("m24", "pm", Map.of(), Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertEquals("m24", result.primaryId());
        assertEquals("pm", result.sidearmId());
    }

    @Test
    void fallsBackWhenSavedWeaponRemovedFromPool() {
        KitDefinition definition = kit(List.of(weapon("svd", "")), List.of(weapon("pm", "")));
        Loadout saved = new Loadout("deleted_gun", "pm", Map.of(), Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertEquals("svd", result.primaryId());
    }

    @Test
    void fallsBackWhenSavedWeaponIsRankLocked() {
        KitDefinition definition = kit(List.of(weapon("svd", ""), weapon("m24", "lieutenant")),
                                       List.of(weapon("pm", "")));
        Loadout saved = new Loadout("m24", "pm", Map.of(), Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(definition, saved, access(Set.of("lieutenant"), Set.of()));

        assertEquals("svd", result.primaryId());
    }

    @Test
    void fallbackSkipsRankLockedAndTeamLockedEntries() {
        KitWeapon locked = weapon("m24", "major");
        KitWeapon foreign = new KitWeapon("mk18", "tacz:mk18", "", "", "", 2, List.of("team2"), Map.of());
        KitWeapon ok = weapon("svd", "");
        KitDefinition definition = kit(List.of(locked, foreign, ok), List.of());

        Loadout result = LoadoutValidator.validate(definition, Loadout.empty(),
                access(Set.of("major"), Set.of("team2")));

        assertEquals("svd", result.primaryId());
    }

    @Test
    void emptyIdWhenNothingAvailable() {
        KitDefinition definition = kit(List.of(weapon("m24", "major")), List.of());

        Loadout result = LoadoutValidator.validate(definition, Loadout.empty(),
                access(Set.of("major"), Set.of()));

        assertTrue(result.primaryId().isEmpty());
        assertTrue(result.sidearmId().isEmpty());
    }

    @Test
    void dropsAttachmentNotInWhitelist() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:pso1", "", ""))));
        Loadout saved = new Loadout("svd", "", Map.of("scope", "tacz:thermal"), Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved, allowAll());

        assertEquals("svd", result.primaryId());
        assertNull(result.primaryAttachments().get("scope"));
    }

    @Test
    void dropsRankLockedAttachment() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:thermal", "", "lieutenant"))));
        Loadout saved = new Loadout("svd", "", Map.of("scope", "tacz:thermal"), Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved,
                access(Set.of("lieutenant"), Set.of()));

        assertNull(result.primaryAttachments().get("scope"));
    }

    @Test
    void keepsAllowedAttachment() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:pso1", "", ""))));
        Loadout saved = new Loadout("svd", "", Map.of("scope", "tacz:pso1"), Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved, allowAll());

        assertEquals("tacz:pso1", result.primaryAttachments().get("scope"));
    }

    @Test
    void dropsAttachmentRejectedByTacz() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:pso1", "", ""))));
        Loadout saved = new Loadout("svd", "", Map.of("scope", "tacz:pso1"), Map.of(), Map.of());

        KitAccess taczRejects = new KitAccess() {
            @Override public boolean rankOk(String minRank) { return true; }
            @Override public boolean teamOk(KitWeapon weapon) { return true; }
            @Override public boolean teamOk(KitGearItem gear) { return true; }
            @Override public boolean attachmentFits(String gunId, String attachmentId) { return false; }
        };

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved, taczRejects);

        assertNull(result.primaryAttachments().get("scope"));
    }

    @Test
    void attachmentsOfReplacedWeaponAreDropped() {
        KitWeapon svd = new KitWeapon("svd", "tacz:svd", "", "", "", 2, List.of(),
                Map.of("scope", List.of(new KitAttachment("tacz:pso1", "", ""))));
        // Сохранён удалённый ствол вместе с его прицелом — прицел не должен переехать на СВД.
        Loadout saved = new Loadout("deleted", "", Map.of("scope", "tacz:pso1"), Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(kit(List.of(svd), List.of()), saved, allowAll());

        assertEquals("svd", result.primaryId());
        assertTrue(result.primaryAttachments().isEmpty());
    }

    @Test
    void replacesAttachmentsOfOneSlotWithoutTouchingOtherLoadoutParts() {
        Loadout source = new Loadout("ak47", "pm",
                Map.of("scope", "tacz:okp7"), Map.of("muzzle", "tacz:pm_silencer"),
                Map.of("helmet", "m1"));

        Loadout result = source.withAttachments("primary",
                Map.of("scope", "tacz:acog", "muzzle", "tacz:ak_silencer"));

        assertEquals("ak47", result.primaryId());
        assertEquals(Map.of("scope", "tacz:acog", "muzzle", "tacz:ak_silencer"),
                result.primaryAttachments());
        assertEquals(Map.of("muzzle", "tacz:pm_silencer"), result.sidearmAttachments());
        assertEquals("m1", result.gearId("helmet"));
    }

    @Test
    void keepsValidGearChoice() {
        KitDefinition definition = kitWithGear(Map.of("helmet", List.of(gear("m1", ""))));
        Loadout saved = new Loadout("", "", Map.of(), Map.of(), Map.of("helmet", "m1"));

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertEquals("m1", result.gearId("helmet"));
    }

    @Test
    void gearLockedByRankResetsToEmptyInsteadOfFallback() {
        // В отличие от оружия: недоступная запись снаряжения даёт пустой слот, а не
        // подмену на первую доступную (тут это была бы "m2") — «без шлема» законный выбор.
        KitDefinition definition = kitWithGear(
                Map.of("helmet", List.of(gear("m1", "lieutenant"), gear("m2", ""))));
        Loadout saved = new Loadout("", "", Map.of(), Map.of(), Map.of("helmet", "m1"));

        Loadout result = LoadoutValidator.validate(definition, saved, access(Set.of("lieutenant"), Set.of()));

        assertTrue(result.gearId("helmet").isEmpty());
    }

    @Test
    void selectableClassItemUsesSameRankGateAsEquipment() {
        KitDefinition definition = kitWithGear(Map.of("class_item", List.of(
                gear("rpg7", ""), gear("javelin", "lieutenant"))));
        Loadout saved = Loadout.empty().withGear("class_item", "javelin");

        Loadout locked = LoadoutValidator.validate(definition, saved,
                access(Set.of("lieutenant"), Set.of()));
        Loadout allowed = LoadoutValidator.validate(definition, saved, allowAll());

        assertTrue(locked.gearId("class_item").isEmpty());
        assertEquals("javelin", allowed.gearId("class_item"));
    }

    @Test
    void keepsSeveralSelectedSpecialistItems() {
        KitDefinition definition = kitWithGear(Map.of("class_item", List.of(
                gear("radio", ""), gear("binoculars", ""), gear("uav", ""))));
        Loadout saved = Loadout.empty()
                .withSpecialistItem("radio", true)
                .withSpecialistItem("binoculars", true);

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertEquals(List.of("radio", "binoculars"), result.specialistItemIds());
    }

    @Test
    void gearLockedByTeamResetsToEmptyInsteadOfFallback() {
        KitGearItem foreign = new KitGearItem("radio", "warbornrenewed:radio", "", "", List.of("team2"));
        KitDefinition definition = kitWithGear(Map.of("curio:back", List.of(foreign)));
        Loadout saved = new Loadout("", "", Map.of(), Map.of(), Map.of("curio:back", "radio"));

        Loadout result = LoadoutValidator.validate(definition, saved, access(Set.of(), Set.of("team2")));

        assertTrue(result.gearId("curio:back").isEmpty());
    }

    @Test
    void fallsBackWhenSavedWeaponRequiresMissingDonatePermission() {
        KitWeapon free = weapon("ak", "");
        KitWeapon elite = new KitWeapon("elite", "tacz:elite", "", "", "", 2,
                List.of(), Map.of(), "sso");
        KitDefinition definition = kit(List.of(free, elite), List.of());
        Loadout saved = new Loadout("elite", "", Map.of(), Map.of(), Map.of());

        Loadout result = LoadoutValidator.validate(definition, saved,
                access(Set.of(), Set.of(), Set.of("sso")));

        assertEquals("ak", result.primaryId());
    }

    @Test
    void gearWithoutDonatePermissionResetsToEmpty() {
        KitGearItem elite = new KitGearItem("elite_helmet", "minecraft:iron_helmet", "", "",
                List.of(), "sso");
        KitDefinition definition = kitWithGear(Map.of("helmet", List.of(elite)));
        Loadout saved = new Loadout("", "", Map.of(), Map.of(), Map.of("helmet", "elite_helmet"));

        Loadout result = LoadoutValidator.validate(definition, saved,
                access(Set.of(), Set.of(), Set.of("sso")));

        assertTrue(result.gearId("helmet").isEmpty());
    }

    @Test
    void emptyGearChoiceStaysEmptyAndIsNotAnError() {
        KitDefinition definition = kitWithGear(Map.of("helmet", List.of(gear("m1", ""))));

        Loadout result = LoadoutValidator.validate(definition, Loadout.empty(), allowAll());

        assertTrue(result.gearId("helmet").isEmpty());
        assertTrue(result.gear().isEmpty());
    }

    @Test
    void requiredArmbandFallsBackToFirstAvailableChoice() {
        KitGearItem rankLocked = gear("officer_bandage", "lieutenant");
        KitGearItem teamLocked = new KitGearItem("blue_bandage", "warbornrenewed:arm_bandage",
                "", "", List.of("team2"));
        KitGearItem available = gear("red_bandage", "");
        KitDefinition definition = kitWithGear(Map.of(KitGearRules.ARMBAND_SLOT,
                List.of(rankLocked, teamLocked, available)));

        Loadout result = LoadoutValidator.validate(definition, Loadout.empty(),
                access(Set.of("lieutenant"), Set.of("team2")));

        assertEquals("red_bandage", result.gearId(KitGearRules.ARMBAND_SLOT));
    }

    @Test
    void requiredArmbandReplacesRemovedSavedChoice() {
        KitDefinition definition = kitWithGear(Map.of(KitGearRules.ARMBAND_SLOT,
                List.of(gear("red_bandage", ""))));
        Loadout saved = Loadout.empty().withGear(KitGearRules.ARMBAND_SLOT, "deleted_bandage");

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertEquals("red_bandage", result.gearId(KitGearRules.ARMBAND_SLOT));
    }

    @Test
    void requiredArmbandStaysEmptyOnlyWhenNoChoiceIsAvailable() {
        KitDefinition definition = kitWithGear(Map.of(KitGearRules.ARMBAND_SLOT,
                List.of(gear("officer_bandage", "lieutenant"))));

        Loadout result = LoadoutValidator.validate(definition, Loadout.empty(),
                access(Set.of("lieutenant"), Set.of()));

        assertTrue(result.gearId(KitGearRules.ARMBAND_SLOT).isEmpty());
    }

    @Test
    void gearChoiceFromUnknownSlotIsDropped() {
        KitDefinition definition = kitWithGear(Map.of("helmet", List.of(gear("m1", ""))));
        Loadout saved = new Loadout("", "", Map.of(), Map.of(), Map.of("boots", "b1"));

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertTrue(result.gearId("boots").isEmpty());
        assertTrue(result.gear().isEmpty());
    }

    /** Запись специалиста с белым списком типов боеприпаса: сам предмет доступен всем. */
    private static KitGearItem gearWithAmmo(String id, KitAttachment... ammo) {
        return new KitGearItem(id, "superbwarfare:rpg", "", "", List.of(), "", 20, List.of(ammo));
    }

    private static KitDefinition kitWithClassItem(KitGearItem item) {
        return new KitDefinition("sniper", List.of(), List.of(),
                Map.of("class_item", List.of(item)), List.of());
    }

    @Test
    void keepsAvailableAmmoChoice() {
        KitDefinition definition = kitWithClassItem(gearWithAmmo("rpg",
                new KitAttachment("superbwarfare:rocket", "", ""),
                new KitAttachment("superbwarfare:tandem_rocket", "", "sergeant")));
        Loadout saved = new Loadout("", "", Map.of(), Map.of(),
                Map.of("class_item", "rpg"), Map.of("class_item", "superbwarfare:tandem_rocket"));

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertEquals("superbwarfare:tandem_rocket", result.ammoId("class_item"));
    }

    @Test
    void fallsBackToFirstAvailableAmmoWhenRankIsTooLow() {
        KitDefinition definition = kitWithClassItem(gearWithAmmo("rpg",
                new KitAttachment("superbwarfare:rocket", "", ""),
                new KitAttachment("superbwarfare:tandem_rocket", "", "sergeant")));
        Loadout saved = new Loadout("", "", Map.of(), Map.of(),
                Map.of("class_item", "rpg"), Map.of("class_item", "superbwarfare:tandem_rocket"));

        Loadout result = LoadoutValidator.validate(definition, saved, access(Set.of("sergeant"), Set.of()));

        assertEquals("superbwarfare:rocket", result.ammoId("class_item"));
    }

    @Test
    void ammoChoiceIsDroppedWithoutWhitelist() {
        KitDefinition definition = kitWithClassItem(gearWithAmmo("rpg"));
        Loadout saved = new Loadout("", "", Map.of(), Map.of(),
                Map.of("class_item", "rpg"), Map.of("class_item", "superbwarfare:rocket"));

        Loadout result = LoadoutValidator.validate(definition, saved, allowAll());

        assertTrue(result.ammoId("class_item").isEmpty());
    }

    @Test
    void changingGearResetsAmmoChoice() {
        Loadout saved = new Loadout("", "", Map.of(), Map.of(),
                Map.of("class_item", "rpg"), Map.of("class_item", "superbwarfare:rocket"));

        assertTrue(saved.withGear("class_item", "igla").ammoId("class_item").isEmpty());
    }
}
