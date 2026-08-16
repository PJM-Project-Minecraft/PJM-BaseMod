package ru.liko.pjmbasemod.common.rally;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Чистая арифметика ралли: расход возрождений, накопление присутствия врага
 * и отбор доступных точек. Всё, что можно проверить без сервера.
 */
class RallyRulesTest {

    // ------------------------------------------------- присутствие врага

    @Test
    void enemySecondsGrowWhileEnemyStands() {
        assertEquals(1, RallyRules.accumulateEnemySeconds(0, true));
        assertEquals(2, RallyRules.accumulateEnemySeconds(1, true));
    }

    @Test
    void enemySecondsResetWhenEnemyLeaves() {
        // Ключевое: счётчик именно непрерывный. Иначе ралли снёс бы любой проход мимо,
        // растянутый на всю битву.
        assertEquals(0, RallyRules.accumulateEnemySeconds(29, false));
    }

    @Test
    void destroyedOnlyWhenThresholdReached() {
        assertFalse(RallyRules.destroyedByEnemy(29, 30));
        assertTrue(RallyRules.destroyedByEnemy(30, 30));
        assertTrue(RallyRules.destroyedByEnemy(31, 30));
    }

    @Test
    void zeroThresholdNeverDestroys() {
        // 0 в конфиге = механика выключена, а не «сносится мгновенно».
        assertFalse(RallyRules.destroyedByEnemy(999, 0));
    }

    // ------------------------------------------------- дистанция между ралли

    @Test
    void tooCloseUsesPlanarDistance() {
        assertTrue(RallyRules.tooClose(0, 0, 50, 0, 100));
        assertFalse(RallyRules.tooClose(0, 0, 100, 0, 100));
        assertFalse(RallyRules.tooClose(0, 0, 101, 0, 100));
    }

    @Test
    void tooCloseIsDiagonalAware() {
        // 71,71 по диагонали — это ~100.4 блока, ограничение в 100 пройдено.
        assertFalse(RallyRules.tooClose(0, 0, 71, 71, 100));
        // 70,70 — это ~99.0, слишком близко.
        assertTrue(RallyRules.tooClose(0, 0, 70, 70, 100));
    }

    @Test
    void zeroMinDistanceAllowsAnything() {
        assertFalse(RallyRules.tooClose(0, 0, 0, 0, 0));
    }

    // ------------------------------------------------- доступность точки

    @Test
    void availableWhenSpawnsLeftAndNoEnemyAndNoCooldown() {
        assertTrue(RallyRules.available(9, 0, false));
    }

    @Test
    void exhaustedRallyIsUnavailable() {
        assertFalse(RallyRules.available(0, 0, false));
    }

    @Test
    void cooldownBlocksAvailability() {
        assertFalse(RallyRules.available(9, 5, false));
    }

    @Test
    void enemyNearbyBlocksAvailability() {
        assertFalse(RallyRules.available(9, 0, true));
    }

    // ------------------------------------------------- управление и звук

    @Test
    void onlyEnabledSquadLeaderCanManageRally() {
        assertTrue(RallyRules.canManage(true, true, true, true));
        assertFalse(RallyRules.canManage(false, true, true, true));
        assertFalse(RallyRules.canManage(true, false, true, true));
        assertFalse(RallyRules.canManage(true, true, false, true));
        assertFalse(RallyRules.canManage(true, true, true, false));
    }

    @Test
    void rallyCanBeRenewedOnlyOnItsLastSpawn() {
        assertFalse(RallyRules.canRenew(9));
        assertFalse(RallyRules.canRenew(2));
        assertTrue(RallyRules.canRenew(1));
        assertFalse(RallyRules.canRenew(0));
    }

}
