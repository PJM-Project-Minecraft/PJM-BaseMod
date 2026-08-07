package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Окна `match.scheduleWindows`: когда раунду вообще разрешено стартовать. */
class ScheduleWindowTest {

    private static int at(int hours, int minutes) {
        return hours * 60 + minutes;
    }

    @Test
    void noWindowsMeansAlwaysOpen() {
        assertTrue(MatchRules.withinSchedule(List.of(), at(4, 0)));
        assertTrue(MatchRules.withinSchedule(null, at(4, 0)));
    }

    @Test
    void plainWindowIncludesItsBounds() {
        List<String> windows = List.of("19:00-23:30");
        assertFalse(MatchRules.withinSchedule(windows, at(18, 59)));
        assertTrue(MatchRules.withinSchedule(windows, at(19, 0)));
        assertTrue(MatchRules.withinSchedule(windows, at(23, 30)));
        assertFalse(MatchRules.withinSchedule(windows, at(23, 31)));
    }

    @Test
    void windowAcrossMidnightWrapsAround() {
        List<String> windows = List.of("22:00-02:00");
        assertTrue(MatchRules.withinSchedule(windows, at(23, 15)));
        assertTrue(MatchRules.withinSchedule(windows, at(1, 30)));
        assertFalse(MatchRules.withinSchedule(windows, at(12, 0)));
    }

    @Test
    void anyOfSeveralWindowsIsEnough() {
        List<String> windows = List.of("10:00-12:00", "19:00-21:00");
        assertTrue(MatchRules.withinSchedule(windows, at(11, 0)));
        assertTrue(MatchRules.withinSchedule(windows, at(20, 0)));
        assertFalse(MatchRules.withinSchedule(windows, at(15, 0)));
    }

    @Test
    void garbageWindowsDoNotLockTheServerOut() {
        // Опечатка в конфиге не должна означать «бой не начнётся никогда»: строк, которые
        // вообще разбираются, нет — значит ограничения нет.
        assertTrue(MatchRules.withinSchedule(List.of("вечером", "25:00-99:99", ""), at(3, 0)));
        // А вот если хоть одно окно валидно, мусорные соседи его не расширяют.
        assertFalse(MatchRules.withinSchedule(List.of("мусор", "19:00-20:00"), at(3, 0)));
    }

    @Test
    void scheduleIsTheFirstReasonTheLobbyReports() {
        MatchRules.LobbyGate gate = MatchRules.lobbyGate(0, 8, List.of(), List.of(), false);
        assertFalse(gate.open());
        assertEquals("schedule", gate.reason());
    }
}
