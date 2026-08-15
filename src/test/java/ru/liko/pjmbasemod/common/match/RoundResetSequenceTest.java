package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RoundResetSequenceTest {

    @Test
    void снимаетScoreboardКомандыДоПовторногоОткрытияМеню() {
        List<String> calls = new ArrayList<>();

        RoundResetSequence.removeTeamsBeforeReset(
                () -> {
                    calls.add("remove_teams");
                    return 0;
                },
                () -> calls.add("reset_and_resync"));

        assertEquals(List.of("remove_teams", "reset_and_resync"), calls);
    }
}
