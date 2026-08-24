package ru.liko.pjmbasemod.common.construction;

import org.junit.jupiter.api.Test;
import ru.liko.pjmbasemod.common.match.MatchPhase;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SandbagRulesTest {

    @Test
    void placementKindsUseStableProtocolIdsAndOnlyExposeApprovedVariants() {
        assertEquals(PlacementKind.HIGH_SANDBAG_WALL, PlacementKind.byId(2));
        assertEquals(PlacementKind.HIGH_SANDBAG_CORNER, PlacementKind.byId(3));
        assertNull(PlacementKind.byId(4));

        Set<PlacementKind> sandbags = new HashSet<>();
        for (PlacementKind kind : PlacementKind.values()) {
            if (kind.isSandbag()) sandbags.add(kind);
        }
        assertEquals(Set.of(PlacementKind.HIGH_SANDBAG_WALL, PlacementKind.HIGH_SANDBAG_CORNER), sandbags);
    }

    @Test
    void squadCapacityAndApprovedCostsAreExact() {
        assertEquals(24, SandbagRules.SQUAD_CAPACITY);
        assertEquals(1, SandbagRules.cost(PlacementKind.HIGH_SANDBAG_WALL));
        assertEquals(2, SandbagRules.cost(PlacementKind.HIGH_SANDBAG_CORNER));
        assertEquals(0, SandbagRules.cost(PlacementKind.RALLY));
        assertEquals(0, SandbagRules.cost(PlacementKind.AMMO_PALLET));

        assertTrue(SandbagRules.hasCapacity(23, PlacementKind.HIGH_SANDBAG_WALL));
        assertFalse(SandbagRules.hasCapacity(24, PlacementKind.HIGH_SANDBAG_WALL));
        assertTrue(SandbagRules.hasCapacity(22, PlacementKind.HIGH_SANDBAG_CORNER));
        assertFalse(SandbagRules.hasCapacity(23, PlacementKind.HIGH_SANDBAG_CORNER));
    }

    @Test
    void constructionIsLimitedToLiveRoundPhases() {
        assertFalse(SandbagRules.isConstructionPhase(MatchPhase.LOBBY));
        assertTrue(SandbagRules.isConstructionPhase(MatchPhase.STAGING));
        assertTrue(SandbagRules.isConstructionPhase(MatchPhase.BATTLE));
        assertFalse(SandbagRules.isConstructionPhase(MatchPhase.RESULTS));
    }

    @Test
    void onlyManualDismantleRefundsCapacity() {
        assertTrue(SandbagRemovalReason.MANUAL_DISMANTLE.refundsCapacity());
        assertFalse(SandbagRemovalReason.DESTROYED.refundsCapacity());
        assertFalse(SandbagRemovalReason.ROUND_CLEANUP.refundsCapacity());
    }
}
