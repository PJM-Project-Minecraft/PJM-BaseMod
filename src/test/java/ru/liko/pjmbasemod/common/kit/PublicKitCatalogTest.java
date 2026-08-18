package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublicKitCatalogTest {

    @Test
    void hidesPermissionNodesAndNbtAndFallsBackToRegistryIds() {
        KitConfig config = KitConfig.fromJson("""
                {"kits":{"special_forces":{
                  "primary":[{"id":"rifle","gunId":"tacz:ak47","permission":"secret.node","magazines":4}],
                  "gear":{"chest":[{"id":"armor","itemId":"minecraft:diamond_chestplate","nbt":"{damage:1}","permission":"donor"}]},
                  "fixed":[{"id":"food","itemId":"minecraft:bread","count":3}]
                }}}
                """).normalized();

        String json = PublicKitCatalog.from(config, gunId -> "tacz:ammo_762x39").toJson();
        assertTrue(json.contains("tacz:ak47"));
        assertTrue(json.contains("minecraft:diamond_chestplate"));
        assertTrue(json.contains("\"restricted\":true"));
        assertTrue(json.contains("tacz:ammo_762x39"));
        assertFalse(json.contains("secret.node"));
        assertFalse(json.contains("damage:1"));
    }
}
