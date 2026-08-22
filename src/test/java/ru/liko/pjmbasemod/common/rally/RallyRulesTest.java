package ru.liko.pjmbasemod.common.rally;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Чистые правила ралли: без сервера проверяем блокировку спавна и пересечение таймеров. */
class RallyRulesTest {

    @Test
    void rallyHasUnlimitedSpawnsButKeepsTheSharedCooldown() {
        assertTrue(RallyRules.available(0, false));
        assertFalse(RallyRules.available(1, false));
    }

    @Test
    void enemyOnlyBlocksTheSpawn() {
        assertFalse(RallyRules.available(0, true));
    }

    @Test
    void activeSabotageBlocksSpawnImmediately() {
        assertFalse(RallyRules.available(0, false, true));
        assertTrue(RallyRules.available(0, false, false));
    }

    @Test
    void onlyOpposingTeamsCanStartSabotage() {
        assertTrue(RallyRules.opposingTeams("red", "blue"));
        assertFalse(RallyRules.opposingTeams("red", "red"));
        assertFalse(RallyRules.opposingTeams("", "blue"));
        assertFalse(RallyRules.opposingTeams(null, "blue"));
    }

    @Test
    void anyMemberOfOwningTeamCanStopSabotage() {
        assertTrue(RallyRules.alliedTeams("red", "red"));
        assertFalse(RallyRules.alliedTeams("blue", "red"));
        assertFalse(RallyRules.alliedTeams(null, "red"));
    }

    @Test
    void relocationWindowIsOpenOnlyBeforeItsDeadline() {
        assertTrue(RallyRules.canRelocate(2_399L, 2_400L));
        assertFalse(RallyRules.canRelocate(2_400L, 2_400L));
    }

    @Test
    void overlappingPlacementCooldownsUseTheLaterDeadline() {
        assertEquals(12_000L, RallyRules.laterCooldown(6_000L, 12_000L));
        assertEquals(12_000L, RallyRules.laterCooldown(12_000L, 6_000L));
    }

    @Test
    void tooCloseUsesPlanarDistance() {
        assertTrue(RallyRules.tooClose(0, 0, 50, 0, 100));
        assertFalse(RallyRules.tooClose(0, 0, 100, 0, 100));
    }

    @Test
    void onlyEnabledSquadLeaderCanManageRally() {
        assertTrue(RallyRules.canManage(true, true, true, true));
        assertFalse(RallyRules.canManage(false, true, true, true));
    }
}
