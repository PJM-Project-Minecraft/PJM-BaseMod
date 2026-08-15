package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchResultsSequenceTest {

    @Test
    void телепортВЛоббиПредшествуетСинхронизацииИтогов() {
        List<String> calls = new ArrayList<>();

        MatchResultsSequence.enter(
                () -> calls.add("stabilize"),
                () -> calls.add("teleport"),
                () -> calls.add("clear_entities"),
                () -> calls.add("sync_results"));

        assertEquals(List.of("stabilize", "teleport", "clear_entities", "sync_results"), calls);
    }
}
