package ru.liko.pjmbasemod.common.construction;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstructionOwnershipRulesTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID LEADER = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID ALLY = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @Test
    void authorCanDismantleOwnConstructionWithoutLeaderRole() {
        assertTrue(ConstructionOwnershipRules.canDismantle(
                OWNER, false, "team2", 7, OWNER, "team2", 7));
    }

    @Test
    void currentSquadLeaderCanDismantleConstructionOfOwnSquad() {
        assertTrue(ConstructionOwnershipRules.canDismantle(
                LEADER, true, "team2", 7, OWNER, "team2", 7));
    }

    @Test
    void ordinaryAllyCannotDismantleSomeoneElsesConstruction() {
        assertFalse(ConstructionOwnershipRules.canDismantle(
                ALLY, false, "team2", 7, OWNER, "team2", 7));
    }

    @Test
    void leaderCannotDismantleAnotherSquadsOrEnemyConstruction() {
        assertFalse(ConstructionOwnershipRules.canDismantle(
                LEADER, true, "team2", 8, OWNER, "team2", 7));
        assertFalse(ConstructionOwnershipRules.canDismantle(
                LEADER, true, "team1", 7, OWNER, "team2", 7));
    }

    @Test
    void legacyPalletAdoptsOnlyUniqueNearbyAnchorOfItsAuthor() {
        ConstructionOwnershipRules.AnchorCandidate anchor = anchor(
                "00000000-0000-0000-0000-000000000010", OWNER,
                "minecraft:overworld", 10.0D, 10.0D);

        assertSame(anchor, ConstructionOwnershipRules.findLegacyAnchor(
                List.of(anchor), OWNER, "minecraft:overworld", 35.0D, 10.0D, 50.0D));
        assertNull(ConstructionOwnershipRules.findLegacyAnchor(
                List.of(anchor), ALLY, "minecraft:overworld", 35.0D, 10.0D, 50.0D));
        assertNull(ConstructionOwnershipRules.findLegacyAnchor(
                List.of(anchor), OWNER, "minecraft:the_nether", 35.0D, 10.0D, 50.0D));
        assertNull(ConstructionOwnershipRules.findLegacyAnchor(
                List.of(anchor), OWNER, "minecraft:overworld", 60.001D, 10.0D, 50.0D));
    }

    @Test
    void legacyPalletRejectsAmbiguousParent() {
        ConstructionOwnershipRules.AnchorCandidate first = anchor(
                "00000000-0000-0000-0000-000000000010", OWNER,
                "minecraft:overworld", 0.0D, 0.0D);
        ConstructionOwnershipRules.AnchorCandidate second = anchor(
                "00000000-0000-0000-0000-000000000011", OWNER,
                "minecraft:overworld", 20.0D, 0.0D);

        assertNull(ConstructionOwnershipRules.findLegacyAnchor(
                List.of(first, second), OWNER, "minecraft:overworld", 10.0D, 0.0D, 50.0D));
    }

    private static ConstructionOwnershipRules.AnchorCandidate anchor(
            String id, UUID owner, String dimension, double x, double z) {
        return new ConstructionOwnershipRules.AnchorCandidate(
                UUID.fromString(id), owner, dimension, x, z);
    }
}
