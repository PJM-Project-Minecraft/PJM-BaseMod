package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;
import ru.liko.pjmbasemod.common.role.CombatRole;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitConfigTest {

    @Test
    void migratesLegacySniperKitToRecon() {
        String json = """
                { "schemaVersion": 1,
                  "kits": {
                    "sniper": {
                      "primary": [ { "id": "svd", "gunId": "tacz:svd", "magazines": 4 } ],
                      "sidearm": [ { "id": "pm", "gunId": "tacz:pm" } ],
                      "fixed":   [ { "itemId": "minecraft:bread", "count": 2 } ] } } }
                """;

        KitConfig config = KitConfig.fromJson(json).normalized();
        KitDefinition recon = config.kits().get("recon");

        assertNotNull(recon);
        assertEquals("recon", recon.roleId());
        assertEquals(1, recon.primary().size());
        assertEquals("svd", recon.primary().getFirst().id());
        assertEquals("tacz:svd", recon.primary().getFirst().gunId());
        assertEquals(4, recon.primary().getFirst().magazines());
        assertEquals("pm", recon.sidearm().getFirst().id());
        assertEquals(2, recon.fixed().getFirst().count());
        assertFalse(recon.fixed().getFirst().id().isBlank());
        assertFalse(config.kits().containsKey("sniper"));
    }

    @Test
    void supportReadsLegacyMachineGunnerKitUntilConfigIsMigrated() {
        KitConfig config = KitConfig.fromJson("""
                { "kits": { "machine_gunner": {
                  "primary": [ { "id": "pkm", "gunId": "tacz:pkm" } ]
                } } }
                """).normalized();

        KitDefinition support = config.kit("support");

        assertEquals("pkm", support.primary().getFirst().id());
        assertEquals("tacz:pkm", support.primary().getFirst().gunId());
        assertTrue(config.kits().containsKey("support"));
        assertFalse(config.kits().containsKey("machine_gunner"));
    }

    @Test
    void explicitSupportKitWinsOverLegacyMachineGunnerSection() {
        KitConfig config = KitConfig.fromJson("""
                { "kits": {
                  "machine_gunner": { "primary": [ { "id": "old", "gunId": "tacz:pkm" } ] },
                  "support": { "primary": [ { "id": "new", "gunId": "tacz:m249" } ] }
                } }
                """).normalized();

        assertEquals("new", config.kit("support").primary().getFirst().id());
        assertFalse(config.kits().containsKey("machine_gunner"));
    }

    @Test
    void explicitReconKitWinsOverLegacySniperSection() {
        KitConfig config = KitConfig.fromJson("""
                { "kits": {
                  "sniper": { "primary": [ { "id": "old", "gunId": "tacz:svd" } ] },
                  "recon": { "primary": [ { "id": "new", "gunId": "tacz:m200" } ] }
                } }
                """).normalized();

        assertEquals("new", config.kit("recon").primary().getFirst().id());
        assertFalse(config.kits().containsKey("sniper"));
    }

    @Test
    void normalizeDropsEntriesWithBlankIdOrGun() {
        String json = """
                { "kits": { "assault": { "primary": [
                    { "id": "", "gunId": "tacz:ak47" },
                    { "id": "ak", "gunId": "" },
                    { "id": "  ", "gunId": "  " },
                    { "id": "good", "gunId": "tacz:ak47" } ] } } }
                """;

        KitDefinition assault = KitConfig.fromJson(json).normalized().kits().get("assault");

        assertEquals(1, assault.primary().size());
        assertEquals("good", assault.primary().getFirst().id());
    }

    @Test
    void normalizeDropsDuplicateIdsKeepingFirst() {
        String json = """
                { "kits": { "assault": { "primary": [
                    { "id": "ak", "gunId": "tacz:ak47", "displayName": "первый" },
                    { "id": "ak", "gunId": "tacz:ak74", "displayName": "второй" } ] } } }
                """;

        KitDefinition assault = KitConfig.fromJson(json).normalized().kits().get("assault");

        assertEquals(1, assault.primary().size());
        assertEquals("первый", assault.primary().getFirst().displayName());
    }

    @Test
    void normalizeClampsMagazinesAndTrimsIds() {
        String json = """
                { "kits": { "medic": { "primary": [
                    { "id": "  AKS  ", "gunId": "  tacz:aks74u  ", "magazines": 99 },
                    { "id": "pp", "gunId": "tacz:pp19", "magazines": -5 } ] } } }
                """;

        KitDefinition medic = KitConfig.fromJson(json).normalized().kits().get("medic");

        assertEquals("aks", medic.primary().getFirst().id());
        assertEquals("tacz:aks74u", medic.primary().getFirst().gunId());
        assertEquals(16, medic.primary().getFirst().magazines());
        assertEquals(0, medic.primary().get(1).magazines());
    }

    @Test
    void normalizeReplacesNullCollectionsWithEmpty() {
        String json = """
                { "kits": { "crew": { "primary": [ { "id": "a", "gunId": "tacz:x" } ] } } }
                """;

        KitDefinition crew = KitConfig.fromJson(json).normalized().kits().get("crew");

        assertNotNull(crew.sidearm());
        assertTrue(crew.sidearm().isEmpty());
        assertNotNull(crew.fixed());
        assertTrue(crew.fixed().isEmpty());
        assertNotNull(crew.primary().getFirst().attachments());
        assertNotNull(crew.primary().getFirst().allowedTeams());
    }

    @Test
    void normalizeKeepsAttachmentsAndLowercasesSlots() {
        String json = """
                { "kits": { "sniper": { "primary": [ { "id": "svd", "gunId": "tacz:svd",
                    "attachments": {
                      "SCOPE": [ { "id": "tacz:pso1" },
                                 { "id": "tacz:thermal", "minRank": "lieutenant" } ] } } ] } } }
                """;

        KitWeapon svd = KitConfig.fromJson(json).normalized().kits().get("recon").primary().getFirst();

        List<KitAttachment> scope = svd.attachments().get("scope");
        assertNotNull(scope);
        assertEquals(2, scope.size());
        assertEquals("tacz:pso1", scope.getFirst().id());
        assertEquals("lieutenant", scope.get(1).minRank());
    }

    @Test
    void parsesGearSectionAndLowercasesSlotIds() {
        String json = """
                { "kits": { "assault": { "gear": {
                    "HELMET": [ { "id": "m1", "itemId": "warbornrenewed:helmet_m1" } ],
                    "chest": [ { "id": "vest", "itemId": "warbornrenewed:vest", "minRank": "corporal" } ],
                    "curio:back": [ { "id": "radio", "itemId": "warbornrenewed:backpack-ussr-radio",
                                      "allowedTeams": ["team1"] } ]
                  } } } }
                """;

        KitDefinition assault = KitConfig.fromJson(json).normalized().kits().get("assault");

        assertEquals(1, assault.gearPool("helmet").size());
        assertEquals("m1", assault.gearPool("helmet").getFirst().id());
        assertEquals("warbornrenewed:helmet_m1", assault.gearPool("helmet").getFirst().itemId());
        assertEquals("corporal", assault.gearPool("chest").getFirst().minRank());
        assertEquals(List.of("team1"), assault.gearPool("curio:back").getFirst().allowedTeams());
    }

    @Test
    void parsesSelectableClassItemWithAmmoCount() {
        KitConfig config = KitConfig.fromJson("""
                { "kits": { "anti_tank": { "gear": { "class_item": [
                    { "id": "javelin", "itemId": "superbwarfare:javelin",
                      "displayName": "Javelin", "minRank": "sergeant", "ammoCount": 6 }
                ] } } } }
                """).normalized();

        KitGearItem item = config.kits().get("anti_tank").gearPool("class_item").getFirst();
        assertEquals("javelin", item.id());
        assertEquals("sergeant", item.minRank());
        assertEquals(6, item.ammoCount());
    }

    @Test
    void parsesSelectableMedicalItem() {
        KitConfig config = KitConfig.fromJson("""
                { "kits": { "medic": { "gear": { "medical": [
                    { "id": "first_aid", "itemId": "minecraft:honey_bottle", "ammoCount": 2 }
                ] } } } }
                """).normalized();

        KitGearItem item = config.kits().get("medic").gearPool(KitManager.MEDICAL_SLOT).getFirst();
        assertEquals("first_aid", item.id());
        assertEquals("minecraft:honey_bottle", item.itemId());
        assertEquals(2, item.ammoCount());
    }

    @Test
    void gearAmmoCountIsClamped() {
        KitGearItem negative = new KitGearItem("igla", "superbwarfare:igla_9k38", "", "",
                List.of(), "", -1);
        KitGearItem excessive = new KitGearItem("igla", "superbwarfare:igla_9k38", "", "",
                List.of(), "", KitGearItem.MAX_AMMO + 1);

        assertEquals(0, negative.ammoCount());
        assertEquals(KitGearItem.MAX_AMMO, excessive.ammoCount());
    }

    /**
     * Слот снаряжения не должен опознаваться как слот оружия: прежняя развилка
     * «всё, что не sidearm — это primary» отдавала бы для {@code helmet} пул основного
     * оружия, и действие редактора в слоте брони молча правило бы стволы.
     */
    @Test
    void gearSlotIsNotAWeaponSlot() {
        String json = """
                { "kits": { "assault": {
                    "primary": [ { "id": "ak", "gunId": "tacz:ak47" } ],
                    "sidearm": [ { "id": "pm", "gunId": "tacz:pm" } ],
                    "gear": { "helmet": [ { "id": "m1", "itemId": "minecraft:iron_helmet" } ] } } } }
                """;

        KitDefinition assault = KitConfig.fromJson(json).normalized().kits().get("assault");

        assertTrue(KitDefinition.isWeaponSlot("primary"));
        assertTrue(KitDefinition.isWeaponSlot("SIDEARM"));
        assertFalse(KitDefinition.isWeaponSlot("helmet"));
        assertFalse(KitDefinition.isWeaponSlot("curio:back"));

        assertEquals("ak", assault.pool("primary").getFirst().id());
        assertEquals("pm", assault.pool("sidearm").getFirst().id());
        assertTrue(assault.pool("helmet").isEmpty());
        assertTrue(assault.pool("curio:back").isEmpty());
        assertNull(assault.weapon("helmet", "ak"));
    }

    @Test
    void normalizeDropsGearEntriesWithBlankIdOrItemId() {
        String json = """
                { "kits": { "assault": { "gear": { "helmet": [
                    { "id": "", "itemId": "warbornrenewed:helmet_m1" },
                    { "id": "m1", "itemId": "" },
                    { "id": "  ", "itemId": "  " },
                    { "id": "good", "itemId": "warbornrenewed:helmet_m1" } ] } } } }
                """;

        KitDefinition assault = KitConfig.fromJson(json).normalized().kits().get("assault");

        assertEquals(1, assault.gearPool("helmet").size());
        assertEquals("good", assault.gearPool("helmet").getFirst().id());
    }

    @Test
    void normalizeReplacesNullGearWithEmpty() {
        String json = """
                { "kits": { "crew": { "primary": [ { "id": "a", "gunId": "tacz:x" } ] } } }
                """;

        KitDefinition crew = KitConfig.fromJson(json).normalized().kits().get("crew");

        assertNotNull(crew.gear());
        assertTrue(crew.gear().isEmpty());
        assertTrue(crew.gearPool("helmet").isEmpty());
    }

    @Test
    void roundTripsThroughJson() {
        KitConfig original = KitConfig.fromJson("""
                { "kits": { "assault": { "primary": [ { "id": "ak", "gunId": "tacz:ak47",
                    "magazines": 3, "allowedTeams": ["team1"],
                    "attachments": { "muzzle": [ { "id": "tacz:silencer", "minRank": "sergeant" } ] } } ] } } }
                """).normalized();

        KitConfig reparsed = KitConfig.fromJson(original.toJson()).normalized();

        KitWeapon ak = reparsed.kits().get("assault").primary().getFirst();
        assertEquals("tacz:ak47", ak.gunId());
        assertEquals(3, ak.magazines());
        assertEquals(List.of("team1"), ak.allowedTeams());
        assertEquals("tacz:silencer", ak.attachments().get("muzzle").getFirst().id());
    }

    @Test
    void parsesAndNormalizesDonatePermissionForWeaponsAndGear() {
        KitConfig config = KitConfig.fromJson("""
                { "kits": { "assault": {
                  "primary": [ { "id": "elite", "gunId": "tacz:ak47", "permission": " SSO Elite " } ],
                  "gear": { "helmet": [ { "id": "elite_helmet", "itemId": "minecraft:iron_helmet",
                                            "permission": "SSO Elite" } ] }
                } } }
                """).normalized();

        KitDefinition kit = config.kits().get("assault");
        assertEquals("sso_elite", kit.primary().getFirst().permission());
        assertEquals("sso_elite", kit.gearPool("helmet").getFirst().permission());
        assertEquals("kit.perm.sso_elite", KitPermission.permissionPath("SSO Elite"));
    }

    @Test
    void acceptsFullLuckPermsNodeAndMigratesPreviouslyMangledValue() {
        assertEquals("drone", KitPermission.normalize("pjmbasemod.kit.perm.drone"));
        assertEquals("drone", KitPermission.normalize("pjmbasemodkitpermdrone"));
        assertEquals("kit.perm.drone", KitPermission.permissionPath("pjmbasemod.kit.perm.drone"));
    }

    @Test
    void collectsPermissionsForWeaponsGearAttachmentsAndAmmoOptions() {
        KitConfig config = KitConfig.fromJson("""
                { "kits": { "assault": {
                  "primary": [ { "id": "elite", "gunId": "tacz:ak47", "permission": "weapon",
                    "attachments": { "muzzle": [ { "id": "tacz:silencer", "permission": "attachment" } ] } } ],
                  "gear": { "class_item": [ { "id": "rpg", "itemId": "superbwarfare:rpg_7",
                    "permission": "gear", "ammo": [ { "id": "superbwarfare:rpg_rocket", "permission": "ammo" } ] } ] }
                } } }
                """).normalized();

        assertEquals(Set.of("weapon", "attachment", "gear", "ammo"), KitPermissionKeys.from(config));
    }

    @Test
    void fromJsonOnGarbageReturnsEmptyConfig() {
        KitConfig config = KitConfig.fromJson("{ not json at all").normalized();
        assertNotNull(config.kits());
        assertTrue(config.kits().isEmpty());
    }

    @Test
    void defaultsCoverEveryRoleId() {
        // Ключи дефолтного конфига обязаны совпадать с CombatRole ровно: новая боевая роль
        // без кита в kits.json — это класс, который на респавне не получает ничего.
        Set<String> expected = new LinkedHashSet<>();
        for (CombatRole role : CombatRole.values()) expected.add(role.id());

        assertEquals(expected, KitConfig.defaults().normalized().kits().keySet());
    }

    @Test
    void withAttachmentIgnoresNullSlot() {
        Loadout loadout = new Loadout("ak", "pm", Map.of("scope", "tacz:pso1"), Map.of(), Map.of());

        // Попытка установить обвес в null-слот — возвращает неизменённый loadout
        Loadout result = loadout.withAttachment("primary", null, "tacz:pso1");
        assertEquals("ak", result.primaryId());
        assertEquals(Map.of("scope", "tacz:pso1"), result.primaryAttachments());

        // Попытка удалить обвес из null-слота — возвращает неизменённый loadout
        result = loadout.withAttachment("primary", null, null);
        assertEquals(Map.of("scope", "tacz:pso1"), result.primaryAttachments());

        // Попытка с пустым слотом тоже игнорируется
        result = loadout.withAttachment("primary", "  ", "tacz:pso1");
        assertEquals(Map.of("scope", "tacz:pso1"), result.primaryAttachments());
    }
}
