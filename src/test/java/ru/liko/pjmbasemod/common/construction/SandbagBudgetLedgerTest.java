package ru.liko.pjmbasemod.common.construction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SandbagBudgetLedgerTest {

    private static final SandbagBudgetLedger.SquadKey ALPHA =
            new SandbagBudgetLedger.SquadKey("blue", 1);
    private static final SandbagBudgetLedger.SquadKey BRAVO =
            new SandbagBudgetLedger.SquadKey("blue", 2);

    @Test
    void reservesCapacityPerSquadAndRejectsOverflowAtomically() {
        SandbagBudgetLedger ledger = new SandbagBudgetLedger();

        for (int i = 0; i < 12; i++) {
            assertTrue(ledger.tryReserve(ALPHA, PlacementKind.HIGH_SANDBAG_CORNER));
        }
        assertEquals(24, ledger.used(ALPHA));
        assertFalse(ledger.tryReserve(ALPHA, PlacementKind.HIGH_SANDBAG_WALL));
        assertEquals(24, ledger.used(ALPHA));

        assertTrue(ledger.tryReserve(BRAVO, PlacementKind.HIGH_SANDBAG_WALL));
        assertEquals(1, ledger.used(BRAVO));
    }

    @Test
    void manualDismantleRefundsButCombatDestructionDoesNot() {
        SandbagBudgetLedger ledger = new SandbagBudgetLedger();
        assertTrue(ledger.tryReserve(ALPHA, PlacementKind.HIGH_SANDBAG_CORNER));
        assertEquals(2, ledger.used(ALPHA));

        ledger.onRemoved(ALPHA, PlacementKind.HIGH_SANDBAG_CORNER, SandbagRemovalReason.DESTROYED);
        assertEquals(2, ledger.used(ALPHA));

        assertTrue(ledger.tryReserve(ALPHA, PlacementKind.HIGH_SANDBAG_WALL));
        ledger.onRemoved(ALPHA, PlacementKind.HIGH_SANDBAG_WALL, SandbagRemovalReason.MANUAL_DISMANTLE);
        assertEquals(2, ledger.used(ALPHA));
    }

    @Test
    void roundCleanupResetsEverySquadWithoutTreatingItAsRefund() {
        SandbagBudgetLedger ledger = new SandbagBudgetLedger();
        assertTrue(ledger.tryReserve(ALPHA, PlacementKind.HIGH_SANDBAG_CORNER));
        assertTrue(ledger.tryReserve(BRAVO, PlacementKind.HIGH_SANDBAG_WALL));

        ledger.clearForRoundReset();

        assertEquals(0, ledger.used(ALPHA));
        assertEquals(0, ledger.used(BRAVO));
    }
}
