package ru.liko.pjmbasemod.common.kit;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KitPreviewEquipmentTest {

    @Test
    void classWithoutArmorClearsArmorLeftByPreviousClass() {
        Map<String, String> doll = new LinkedHashMap<>(Map.of(
                "helmet", "assault_helmet",
                "chest", "assault_vest",
                "legs", "assault_legs",
                "boots", "assault_boots"));

        doll.putAll(KitPreviewEquipment.armor(true,
                List.of("helmet", "chest", "legs", "boots"), Map.of(), ""));

        assertEquals(Map.of("helmet", "", "chest", "", "legs", "", "boots", ""), doll);
    }

    @Test
    void currentClassKeepsFixedArmorOutsideSelectableGear() {
        Map<String, String> doll = new LinkedHashMap<>(Map.of(
                "helmet", "fixed_helmet", "chest", "fixed_vest"));

        doll.putAll(KitPreviewEquipment.armor(false,
                List.of("helmet", "chest", "legs", "boots"),
                Map.of("helmet", "selected_helmet"), ""));

        assertEquals(Map.of("helmet", "selected_helmet", "chest", "fixed_vest"), doll);
    }
}
