package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchResultsSequenceTest {

    @Test
    void передИтогамиОчищаетИнвентариКлассыИРалли() {
        List<String> calls = new ArrayList<>();

        MatchResultsSequence.enter(
                () -> calls.add("stabilize"),
                () -> calls.add("clear_inventories"),
                () -> calls.add("clear_roles"),
                () -> calls.add("teleport"),
                () -> calls.add("clear_rallies"),
                () -> calls.add("clear_entities"),
                () -> calls.add("sync_results"));

        assertEquals(List.of("stabilize", "clear_inventories", "clear_roles", "teleport", "clear_rallies",
                "clear_entities", "sync_results"), calls);
    }
}
