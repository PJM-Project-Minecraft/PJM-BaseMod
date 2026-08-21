package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeaponBuildStoreTest {

    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID SECOND_PLAYER = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

    @Test
    void keepsSeparateBuildForEveryPlayerAndGun(@TempDir Path dir) {
        WeaponBuildStore store = new WeaponBuildStore(dir.resolve("weapon_builds.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "assault", "tacz:ak47", Map.of("scope", "tacz:okp7"));
        store.put(PLAYER, "Likonchik", "assault", "tacz:m4a1", Map.of("scope", "tacz:acog"));
        store.put(SECOND_PLAYER, "Second", "assault", "tacz:ak47", Map.of("scope", "tacz:pso1"));

        assertEquals("tacz:okp7", store.find(PLAYER, "assault", "tacz:ak47").orElseThrow().get("scope"));
        assertEquals("tacz:acog", store.find(PLAYER, "assault", "tacz:m4a1").orElseThrow().get("scope"));
        assertEquals("tacz:pso1", store.find(SECOND_PLAYER, "assault", "tacz:ak47").orElseThrow().get("scope"));
    }

    @Test
    void sameGunHasSeparateBuildInEveryClass(@TempDir Path dir) {
        WeaponBuildStore store = new WeaponBuildStore(dir.resolve("weapon_builds.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "assault", "tacz:ak47", Map.of("scope", "tacz:okp7"));
        store.put(PLAYER, "Likonchik", "medic", "tacz:ak47", Map.of("scope", "tacz:acog"));

        assertEquals("tacz:okp7",
                store.find(PLAYER, "assault", "tacz:ak47").orElseThrow().get("scope"));
        assertEquals("tacz:acog",
                store.find(PLAYER, "medic", "tacz:ak47").orElseThrow().get("scope"));
    }

    @Test
    void supportReadsLegacyMachineGunnerBuild(@TempDir Path dir) {
        WeaponBuildStore store = new WeaponBuildStore(dir.resolve("weapon_builds.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "machine_gunner", "tacz:pkm",
                Map.of("scope", "tacz:elcan"));

        assertEquals("tacz:elcan",
                store.find(PLAYER, "support", "tacz:pkm").orElseThrow().get("scope"));
    }

    @Test
    void reconReadsLegacySniperBuild(@TempDir Path dir) {
        WeaponBuildStore store = new WeaponBuildStore(dir.resolve("weapon_builds.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "sniper", "tacz:svd",
                Map.of("scope", "tacz:pso1"));

        assertEquals("tacz:pso1",
                store.find(PLAYER, "recon", "tacz:svd").orElseThrow().get("scope"));
    }

    @Test
    void roundTripsBuildThroughClientFile(@TempDir Path dir) {
        Path file = dir.resolve("weapon_builds.json");
        WeaponBuildStore store = new WeaponBuildStore(file);
        store.load();
        store.put(PLAYER, "Likonchik", "Assault", "TACZ:AK47",
                Map.of("Scope", "TACZ:OKP7", "Muzzle", "TACZ:Silencer"));
        assertTrue(store.saveIfDirty());

        WeaponBuildStore reloaded = new WeaponBuildStore(file);
        reloaded.load();
        Map<String, String> build = reloaded.find(PLAYER, "assault", "tacz:ak47").orElseThrow();

        assertEquals(Map.of("scope", "tacz:okp7", "muzzle", "tacz:silencer"), build);
        assertTrue(Files.exists(file));
    }

    @Test
    void emptyBuildIsStoredAsIntentionalChoice(@TempDir Path dir) {
        Path file = dir.resolve("weapon_builds.json");
        WeaponBuildStore store = new WeaponBuildStore(file);
        store.load();
        store.put(PLAYER, "Likonchik", "assault", "tacz:ak47", Map.of());
        store.saveIfDirty();

        WeaponBuildStore reloaded = new WeaponBuildStore(file);
        reloaded.load();

        assertTrue(reloaded.find(PLAYER, "assault", "tacz:ak47").isPresent());
        assertTrue(reloaded.find(PLAYER, "assault", "tacz:ak47").orElseThrow().isEmpty());
        assertFalse(reloaded.find(PLAYER, "assault", "tacz:m4a1").isPresent());
    }

    @Test
    void corruptFileDoesNotCrashClient(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("weapon_builds.json");
        Files.writeString(file, "{ это не json", StandardCharsets.UTF_8);

        WeaponBuildStore store = new WeaponBuildStore(file);
        store.load();

        assertTrue(store.find(PLAYER, "assault", "tacz:ak47").isEmpty());
    }
}
