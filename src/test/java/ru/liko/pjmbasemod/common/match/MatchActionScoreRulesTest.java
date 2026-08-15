package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchActionScoreRulesTest {

    @Test
    void нулеваяXpНаградаНеОтключаетСчётЗаУбийствоВМатче() {
        assertEquals(100, MatchActionScoreRules.enemyKill(0, 100, true));
        assertEquals(0, MatchActionScoreRules.enemyKill(0, 100, false));
    }

    @Test
    void нулеваяXpНаградаНеОтключаетСчётЗаЗахватВМатче() {
        assertEquals(250, MatchActionScoreRules.capturePoint(0, 250, true));
        assertEquals(0, MatchActionScoreRules.capturePoint(0, 250, false));
    }

    @Test
    void матчевыеВесаНеЗависятОтXpНаград() {
        assertEquals(175, MatchActionScoreRules.enemyKill(999, 175, true));
        assertEquals(400, MatchActionScoreRules.capturePoint(999, 400, true));
        assertEquals(999, MatchActionScoreRules.enemyKill(999, 175, false));
    }
}
