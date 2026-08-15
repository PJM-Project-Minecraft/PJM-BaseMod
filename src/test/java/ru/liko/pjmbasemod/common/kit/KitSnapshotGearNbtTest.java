package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KitSnapshotGearNbtTest {

    @Test
    void gearViewCarriesWarbornColorPatchToClientPreview() {
        String nbt = "{\"warbornrenewed:armor_color\":16711680}";
        KitSnapshot.GearView view = new KitSnapshot.GearView(
                "curio:arms", "red_bandage", "warbornrenewed:arm_bandage", "",
                nbt, false, "", "", 0, "", List.of());

        assertEquals(nbt, view.nbt());
    }
}
