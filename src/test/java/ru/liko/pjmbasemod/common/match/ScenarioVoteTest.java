package ru.liko.pjmbasemod.common.match;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Подсчёт голосов за сценарий следующего раунда. */
class ScenarioVoteTest {

    private static final List<String> CANDIDATES = List.of("kursk_aas", "berlin_invasion", "narva_aas");

    @Test
    void majorityWins() {
        assertEquals("berlin_invasion", MatchRules.voteWinner(CANDIDATES,
                List.of("berlin_invasion", "berlin_invasion", "narva_aas")));
    }

    @Test
    void tieKeepsRotationOrder() {
        // Двое за второй, двое за третий — берём того, кто раньше в ротации.
        assertEquals("berlin_invasion", MatchRules.voteWinner(CANDIDATES,
                List.of("berlin_invasion", "berlin_invasion", "narva_aas", "narva_aas")));
    }

    @Test
    void noVotesFallsBackToNextInRotation() {
        // Пустой сервер обязан вести себя как до появления голосования: следующий по ротации.
        assertEquals("kursk_aas", MatchRules.voteWinner(CANDIDATES, List.of()));
        assertEquals("kursk_aas", MatchRules.voteWinner(CANDIDATES, null));
    }

    @Test
    void votesForUnknownScenariosAreIgnored() {
        // Каталог мог перезагрузиться командой админа между отправкой экрана и кликом.
        assertEquals("kursk_aas", MatchRules.voteWinner(CANDIDATES,
                List.of("stalingrad_aas", "stalingrad_aas")));
    }

    @Test
    void emptyCatalogHasNoWinner() {
        assertNull(MatchRules.voteWinner(List.of(), List.of("kursk_aas")));
        assertNull(MatchRules.voteWinner(null, List.of()));
    }

    @Test
    void firstCandidateCanStillLose() {
        assertEquals("narva_aas", MatchRules.voteWinner(CANDIDATES,
                List.of("kursk_aas", "narva_aas", "narva_aas")));
    }
}
