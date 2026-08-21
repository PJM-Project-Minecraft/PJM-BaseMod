package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitLoadoutStoreTest {

    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void missingFileGivesEmptyLoadout(@TempDir Path dir) {
        KitLoadoutStore store = new KitLoadoutStore(dir.resolve("loadouts.json"));
        store.load();

        assertEquals(Loadout.empty(), store.get(PLAYER, "sniper"));
        assertEquals(0, store.playerCount());
    }

    @Test
    void roundTripsThroughFile(@TempDir Path dir) {
        Path file = dir.resolve("loadouts.json");
        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();
        store.put(PLAYER, "Likonchik", "sniper",
                new Loadout("svd", "pm", Map.of("scope", "tacz:pso1"), Map.of(), Map.of()));
        store.saveIfDirty();

        assertTrue(Files.exists(file));

        KitLoadoutStore reloaded = new KitLoadoutStore(file);
        reloaded.load();
        Loadout result = reloaded.get(PLAYER, "sniper");

        assertEquals("svd", result.primaryId());
        assertEquals("pm", result.sidearmId());
        assertEquals("tacz:pso1", result.primaryAttachments().get("scope"));
        assertEquals(1, reloaded.playerCount());
    }

    @Test
    void keepsSeparateLoadoutPerRole(@TempDir Path dir) {
        KitLoadoutStore store = new KitLoadoutStore(dir.resolve("loadouts.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "sniper", new Loadout("svd", "pm", Map.of(), Map.of(), Map.of()));
        store.put(PLAYER, "Likonchik", "medic", new Loadout("aks", "pm", Map.of(), Map.of(), Map.of()));

        assertEquals("svd", store.get(PLAYER, "sniper").primaryId());
        assertEquals("aks", store.get(PLAYER, "medic").primaryId());
        assertEquals(1, store.playerCount());
    }

    @Test
    void supportReadsLegacyMachineGunnerLoadout(@TempDir Path dir) {
        KitLoadoutStore store = new KitLoadoutStore(dir.resolve("loadouts.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "machine_gunner",
                new Loadout("pkm", "pm", Map.of(), Map.of(), Map.of()));

        assertEquals("pkm", store.get(PLAYER, "support").primaryId());
    }

    @Test
    void reconReadsLegacySniperLoadout(@TempDir Path dir) {
        KitLoadoutStore store = new KitLoadoutStore(dir.resolve("loadouts.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "sniper",
                new Loadout("svd", "pm", Map.of(), Map.of(), Map.of()));

        assertEquals("svd", store.get(PLAYER, "recon").primaryId());
    }

    @Test
    void corruptFileYieldsEmptyStoreInsteadOfThrowing(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("loadouts.json");
        Files.writeString(file, "{ это не json", StandardCharsets.UTF_8);

        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();

        assertEquals(0, store.playerCount());
        assertEquals(Loadout.empty(), store.get(PLAYER, "sniper"));
    }

    @Test
    void saveIsSkippedWhenNothingChanged(@TempDir Path dir) {
        Path file = dir.resolve("loadouts.json");
        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();

        store.saveIfDirty();

        assertFalse(Files.exists(file), "чистый стор не должен создавать файл на пустом месте");
    }

    @Test
    void unknownRoleGivesEmptyLoadout(@TempDir Path dir) {
        KitLoadoutStore store = new KitLoadoutStore(dir.resolve("loadouts.json"));
        store.load();
        store.put(PLAYER, "Likonchik", "sniper", new Loadout("svd", "pm", Map.of(), Map.of(), Map.of()));

        assertEquals(Loadout.empty(), store.get(PLAYER, "pilot"));
    }

    @Test
    void nickIsPersistedForHumanReadability(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("loadouts.json");
        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();
        store.put(PLAYER, "Likonchik", "sniper", new Loadout("svd", "", Map.of(), Map.of(), Map.of()));
        store.saveIfDirty();

        assertTrue(Files.readString(file, StandardCharsets.UTF_8).contains("Likonchik"));
    }

    @Test
    void roundTripsGearThroughFile(@TempDir Path dir) {
        Path file = dir.resolve("loadouts.json");
        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();
        store.put(PLAYER, "Likonchik", "sniper", new Loadout("svd", "pm", Map.of(), Map.of(),
                Map.of("helmet", "m1", "curio:back", "radio")));
        store.saveIfDirty();

        KitLoadoutStore reloaded = new KitLoadoutStore(file);
        reloaded.load();
        Loadout result = reloaded.get(PLAYER, "sniper");

        assertEquals("m1", result.gearId("helmet"));
        assertEquals("radio", result.gearId("curio:back"));
    }

    @Test
    void roundTripsSeveralSpecialistItemsThroughFile(@TempDir Path dir) {
        Path file = dir.resolve("loadouts.json");
        KitLoadoutStore store = new KitLoadoutStore(file);
        store.load();
        store.put(PLAYER, "Likonchik", "engineer", Loadout.empty()
                .withSpecialistItem("radio", true)
                .withSpecialistItem("toolkit", true));
        store.saveIfDirty();

        KitLoadoutStore reloaded = new KitLoadoutStore(file);
        reloaded.load();

        assertEquals(List.of("radio", "toolkit"),
                reloaded.get(PLAYER, "engineer").specialistItemIds());
    }
}
