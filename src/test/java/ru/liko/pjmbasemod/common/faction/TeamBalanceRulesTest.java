package ru.liko.pjmbasemod.common.faction;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TeamBalanceRulesTest {

    @Test
    void скрытаяФракцияСценарияНеСтановитсяЛожнойНаименьшей() {
        Map<String, Integer> playing = new LinkedHashMap<>();
        playing.put("team1", 2);
        playing.put("team2", 1);

        TeamBalanceRules.Decision decision = TeamBalanceRules.check(
                playing, List.of("team1", "team2", "team3"), "team2", 4, 45);

        assertTrue(decision.allowed());
        assertEquals("team2", decision.suggestedTeamId());
    }

    @Test
    void перегруженнаяСторонаБлокируетсяСПонятнойПодсказкой() {
        Map<String, Integer> playing = new LinkedHashMap<>();
        playing.put("team1", 3);
        playing.put("team2", 1);

        TeamBalanceRules.Decision decision = TeamBalanceRules.check(
                playing, List.of("team1", "team2", "team3"), "team1", 4, 60);

        assertFalse(decision.allowed());
        assertEquals("team2", decision.suggestedTeamId());
    }
}
