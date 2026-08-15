package ru.liko.pjmbasemod;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfigMatchScoreTest {

    @Test
    void матчИмеетСамостоятельныеВесаУбийстваИЗахвата() {
        Config.Match match = new Config.Match();

        assertEquals(100, match.enemyKillScore);
        assertEquals(250, match.capturePointScore);
    }

    @Test
    void отрицательныеВесаКлампятсяКНулю() {
        Config.Match match = new Config.Match();
        match.enemyKillScore = -1;
        match.capturePointScore = -1;

        match.normalize();

        assertEquals(0, match.enemyKillScore);
        assertEquals(0, match.capturePointScore);
    }
}
