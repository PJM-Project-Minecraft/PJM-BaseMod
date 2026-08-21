package ru.liko.pjmbasemod.common.squad;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SquadCohesionRulesTest {

    @Test
    void полуторныйМножительОкругляетНаградуДоБлижайшегоЦелого() {
        assertEquals(8, SquadCohesionRules.applyRewardMultiplier(5, 1.5));
    }

    @Test
    void штрафНеУсиливается() {
        assertEquals(-100, SquadCohesionRules.applyRewardMultiplier(-100, 1.5));
    }

    @Test
    void единичныйМножительОтключаетБонус() {
        assertEquals(100, SquadCohesionRules.applyRewardMultiplier(100, 1.0));
    }
}
