package ru.liko.pjmbasemod.common.construction;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstructionRulesTest {

    @Test
    void buildZoneIncludesItsExactBoundary() {
        assertTrue(ConstructionRules.withinBuildZone(
                "minecraft:overworld", 4, 50.0D, 0.0D,
                "minecraft:overworld", 4, 0.0D, 0.0D, 50.0D));
        assertTrue(ConstructionRules.withinBuildZone(
                "minecraft:overworld", 4, 49.999D, 0.0D,
                "minecraft:overworld", 4, 0.0D, 0.0D, 50.0D));
        assertFalse(ConstructionRules.withinBuildZone(
                "minecraft:overworld", 4, 50.001D, 0.0D,
                "minecraft:overworld", 4, 0.0D, 0.0D, 50.0D));
    }

    @Test
    void buildZoneRequiresTheSameDimensionAndSquad() {
        assertFalse(ConstructionRules.withinBuildZone(
                "minecraft:the_nether", 4, 10.0D, 10.0D,
                "minecraft:overworld", 4, 0.0D, 0.0D, 50.0D));
        assertFalse(ConstructionRules.withinBuildZone(
                "minecraft:overworld", 5, 10.0D, 10.0D,
                "minecraft:overworld", 4, 0.0D, 0.0D, 50.0D));
    }

    @Test
    void placementReachIncludesSixBlocksButNothingBeyond() {
        assertTrue(ConstructionRules.withinPlacementReach(6.0D, 0.0D, 0.0D));
        assertTrue(ConstructionRules.withinPlacementReach(2.0D, 3.0D, 4.0D));
        assertFalse(ConstructionRules.withinPlacementReach(6.001D, 0.0D, 0.0D));
    }

    @Test
    void yawSnapsToFifteenDegreesAndWraps() {
        assertEquals(15.0F, ConstructionRules.snapYaw(8.0F));
        assertEquals(0.0F, ConstructionRules.snapYaw(359.0F));
        assertEquals(345.0F, ConstructionRules.snapYaw(-16.0F));
    }

    @Test
    void placementFailuresExposeStableLocalizationKeys() {
        assertEquals("message.pjmbasemod.construction.outside_zone",
                PlacementFailure.OUTSIDE_BUILD_ZONE.translationKey());
        assertEquals(PlacementFailure.NO_SURFACE,
                PlacementFailure.byId(PlacementFailure.NO_SURFACE.id()));
        assertEquals(PlacementFailure.SERVER_REJECTED, PlacementFailure.byId(999));

        Set<Integer> ids = new HashSet<>();
        Set<String> keys = new HashSet<>();
        for (PlacementFailure failure : PlacementFailure.values()) {
            assertTrue(ids.add(failure.id()), "duplicate failure id " + failure.id());
            assertTrue(keys.add(failure.translationKey()), "duplicate translation key " + failure.translationKey());
            assertEquals(failure, PlacementFailure.byId(failure.id()));
        }
    }
}
