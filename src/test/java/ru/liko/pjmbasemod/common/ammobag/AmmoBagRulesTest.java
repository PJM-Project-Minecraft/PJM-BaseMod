package ru.liko.pjmbasemod.common.ammobag;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AmmoBagRulesTest {

    @Test
    void successfulRefillConsumesExactlyOneUse() {
        assertEquals(4, AmmoBagRules.consumeUse(5, 90));
        assertEquals(0, AmmoBagRules.consumeUse(1, 1));
    }

    @Test
    void failedRefillDoesNotConsumeUse() {
        assertEquals(5, AmmoBagRules.consumeUse(5, 0));
    }

    @Test
    void onlyExactNonEmptyTeamMatches() {
        assertTrue(AmmoBagRules.sameTeam("blue", "blue"));
        assertFalse(AmmoBagRules.sameTeam("red", "blue"));
        assertFalse(AmmoBagRules.sameTeam("", ""));
        assertFalse(AmmoBagRules.sameTeam(null, "blue"));
    }

    @Test
    void onlyOwnerCanPickUpBag() {
        UUID owner = UUID.randomUUID();
        assertTrue(AmmoBagRules.isOwner(owner, owner));
        assertFalse(AmmoBagRules.isOwner(UUID.randomUUID(), owner));
    }

    @Test
    void bagSettlesOnlyOnDownwardGroundContact() {
        assertTrue(AmmoBagRules.shouldSettle(true, -0.2D));
        assertTrue(AmmoBagRules.shouldSettle(true, 0.0D));
        assertFalse(AmmoBagRules.shouldSettle(true, 0.2D));
        assertFalse(AmmoBagRules.shouldSettle(false, -0.2D));
    }

    @Test
    void playerCanKeepUpToThreeDeployedBags() {
        assertTrue(AmmoBagRules.canDeploy(0));
        assertTrue(AmmoBagRules.canDeploy(2));
        assertFalse(AmmoBagRules.canDeploy(3));
        assertFalse(AmmoBagRules.canDeploy(4));
    }

    @Test
    void bagExpiresAfterThreeMinutesWithoutInteraction() {
        long placedAt = 100L;
        assertFalse(AmmoBagRules.hasTimedOut(placedAt,
                placedAt + AmmoBagRules.INACTIVITY_TIMEOUT_TICKS - 1));
        assertTrue(AmmoBagRules.hasTimedOut(placedAt,
                placedAt + AmmoBagRules.INACTIVITY_TIMEOUT_TICKS));
    }

    @Test
    void legacyTimestampAndClockRollbackDoNotExpireBag() {
        assertFalse(AmmoBagRules.hasTimedOut(-1L, 50_000L));
        assertFalse(AmmoBagRules.hasTimedOut(500L, 499L));
    }

    @Test
    void itemDamageRoundTripsRemainingUses() {
        for (int uses = 0; uses <= AmmoBagRules.MAX_USES; uses++) {
            assertEquals(uses, AmmoBagRules.remainingUsesFromDamage(
                    AmmoBagRules.damageForRemainingUses(uses)));
        }
    }
}
