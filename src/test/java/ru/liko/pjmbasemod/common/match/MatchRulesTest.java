package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Чистая арифметика матча. Три фракции — основной случай, поэтому почти каждый
 * тест проверяет именно трёхстороннюю расстановку, а не дуэль.
 */
class MatchRulesTest {

    private static Map<String, Integer> map(String a, int av, String b, int bv) {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put(a, av);
        m.put(b, bv);
        return m;
    }

    private static Map<String, Integer> map(String a, int av, String b, int bv, String c, int cv) {
        Map<String, Integer> m = map(a, av, b, bv);
        m.put(c, cv);
        return m;
    }

    // ------------------------------------------------------------------ дренаж

    @Test
    void leaderDoesNotDrain() {
        Map<String, Integer> drain = MatchRules.drain(map("t1", 3, "t2", 1), 2);
        assertNull(drain.get("t1"));
    }

    @Test
    void thirdPlaceDrainsFasterThanSecond() {
        // t1 лидер (3), t2 отстаёт на 1, t3 отстаёт на 3
        Map<String, Integer> drain = MatchRules.drain(map("t1", 3, "t2", 2, "t3", 0), 2);
        assertEquals(2, drain.get("t2"));   // 1 точка отставания * 2
        assertEquals(6, drain.get("t3"));   // 3 точки отставания * 2
    }

    @Test
    void tieAtTheTopMeansNobodyDrains() {
        Map<String, Integer> drain = MatchRules.drain(map("t1", 2, "t2", 2), 2);
        assertTrue(drain.isEmpty());
    }

    @Test
    void zeroRateDisablesDrainEntirely() {
        assertTrue(MatchRules.drain(map("t1", 5, "t2", 0), 0).isEmpty());
    }

    @Test
    void drainOfEmptyInputIsEmpty() {
        assertTrue(MatchRules.drain(Map.of(), 2).isEmpty());
    }

    // ------------------------------------------------------------- строгий лидер

    @Test
    void strictLeaderRequiresBeingAboveSecondPlace() {
        assertEquals("t1", MatchRules.strictLeader(map("t1", 5, "t2", 3, "t3", 1)));
    }

    @Test
    void strictLeaderIsNullOnTieAtTheTop() {
        assertNull(MatchRules.strictLeader(map("t1", 5, "t2", 5, "t3", 1)));
    }

    @Test
    void strictLeaderOfSingleSurvivorIsThatSurvivor() {
        assertEquals("t1", MatchRules.strictLeader(Map.of("t1", 0)));
    }

    @Test
    void strictLeaderOfEmptyIsNull() {
        assertNull(MatchRules.strictLeader(Map.of()));
    }

    // ---------------------------------------------------------- победа по таймауту

    @Test
    void timeoutPrefersPoints() {
        String winner = MatchRules.timeoutWinner(
                map("t1", 4, "t2", 2, "t3", 1),
                map("t1", 10, "t2", 300, "t3", 250));
        assertEquals("t1", winner);
    }

    @Test
    void timeoutFallsBackToTicketsWhenPointsTie() {
        String winner = MatchRules.timeoutWinner(
                map("t1", 3, "t2", 3, "t3", 1),
                map("t1", 120, "t2", 200, "t3", 90));
        assertEquals("t2", winner);
    }

    @Test
    void timeoutHasNoWinnerWhenBothMetricsTie() {
        assertNull(MatchRules.timeoutWinner(
                map("t1", 3, "t2", 3),
                map("t1", 100, "t2", 100)));
    }

    // ------------------------------------------------------- буквы точек

    @Test
    void pointLetterStartsAtA() {
        assertEquals("A", MatchRules.pointLetter(0));
        assertEquals("B", MatchRules.pointLetter(1));
        assertEquals("Z", MatchRules.pointLetter(25));
    }

    @Test
    void pointLetterEmptyOutsideAlphabet() {
        // 27-я точка буквы не получает: коробка рисуется пустой, а не с мусорным символом.
        assertEquals("", MatchRules.pointLetter(26));
        assertEquals("", MatchRules.pointLetter(-1));
    }

    // ------------------------------------------------------- счёт раунда → XP

    @Test
    void scoreToXpKeepsValueAtUnitMultiplier() {
        assertEquals(137, MatchRules.scoreToXp(137, 1.0));
    }

    @Test
    void scoreToXpRoundsHalfUp() {
        assertEquals(69, MatchRules.scoreToXp(137, 0.5));
    }

    @Test
    void scoreToXpClampsNegativeToZero() {
        // Тимкиллы и штраф raid_loss могут увести счёт в минус: раунд имеет право
        // не дать ничего, но не имеет права съесть накопленное звание.
        assertEquals(0, MatchRules.scoreToXp(-500, 1.0));
    }

    @Test
    void scoreToXpZeroMultiplierDisablesConversion() {
        assertEquals(0, MatchRules.scoreToXp(1000, 0.0));
    }

    // ------------------------------------------------------- ступень звания

    @Test
    void rankStepIndexFindsLastReachedStep() {
        int[] steps = {0, 500, 1500, 4000};
        assertEquals(0, MatchRules.rankStepIndex(steps, 0));
        assertEquals(1, MatchRules.rankStepIndex(steps, 500));
        assertEquals(1, MatchRules.rankStepIndex(steps, 1499));
        assertEquals(3, MatchRules.rankStepIndex(steps, 999_999));
    }

    @Test
    void rankStepIndexHandlesEmptyAndBelowFirst() {
        assertEquals(-1, MatchRules.rankStepIndex(new int[0], 100));
        assertEquals(-1, MatchRules.rankStepIndex(null, 100));
        // Лестница может начинаться не с нуля — тогда ниже первого порога ступени нет.
        assertEquals(-1, MatchRules.rankStepIndex(new int[]{100, 200}, 50));
    }
}
