package ru.liko.pjmbasemod.common.maprestore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MapRestoreRulesTest {

    @Test
    void recordsOutsideMatchWheneverSubsystemIsEnabled() {
        assertTrue(MapRestoreRules.shouldRecord(
                true, false, false, "minecraft:overworld", "minecraft:overworld"));
    }

    @Test
    void pauseRestoreAndOtherDimensionBlockRecording() {
        assertFalse(MapRestoreRules.shouldRecord(
                true, true, false, "minecraft:overworld", "minecraft:overworld"));
        assertFalse(MapRestoreRules.shouldRecord(
                true, false, true, "minecraft:overworld", "minecraft:overworld"));
        assertFalse(MapRestoreRules.shouldRecord(
                true, false, false, "minecraft:overworld", "minecraft:the_nether"));
    }
}
