package ru.liko.pjmbasemod.common.faction;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Подсчёт голосов на выборах командира. Порядок списка кандидатов — порядок подачи
 * заявок, и именно он решает исход при равенстве.
 */
class CommanderVoteTest {

    private static final UUID ALPHA = UUID.nameUUIDFromBytes("alpha".getBytes());
    private static final UUID BRAVO = UUID.nameUUIDFromBytes("bravo".getBytes());
    private static final UUID CHARLIE = UUID.nameUUIDFromBytes("charlie".getBytes());
    private static final UUID OUTSIDER = UUID.nameUUIDFromBytes("outsider".getBytes());

    // ------------------------------------------------------------------ победитель

    @Test
    void singleCandidateWinsWithoutAnyVotes() {
        assertEquals(ALPHA, CommanderVote.winner(List.of(ALPHA), List.of()));
    }

    @Test
    void majorityWins() {
        // ALPHA — 1, BRAVO — 2, CHARLIE — 0
        UUID winner = CommanderVote.winner(
                List.of(ALPHA, BRAVO, CHARLIE),
                List.of(ALPHA, BRAVO, BRAVO));
        assertEquals(BRAVO, winner);
    }

    @Test
    void tieGoesToTheEarlierApplicant() {
        // BRAVO заявился раньше CHARLIE, у обоих по два голоса
        UUID winner = CommanderVote.winner(
                List.of(BRAVO, CHARLIE),
                List.of(BRAVO, CHARLIE, BRAVO, CHARLIE));
        assertEquals(BRAVO, winner);
    }

    @Test
    void zeroVotesGoesToTheEarlierApplicant() {
        assertEquals(ALPHA, CommanderVote.winner(List.of(ALPHA, BRAVO, CHARLIE), List.of()));
    }

    @Test
    void voteForNonCandidateIsIgnored() {
        UUID winner = CommanderVote.winner(
                List.of(ALPHA, BRAVO),
                List.of(OUTSIDER, OUTSIDER, BRAVO));
        assertEquals(BRAVO, winner);
    }

    @Test
    void noCandidatesMeansNoWinner() {
        assertNull(CommanderVote.winner(List.of(), List.of(ALPHA)));
    }

    // ---------------------------------------------------------------------- подсчёт

    @Test
    void tallyKeepsCandidatesWithoutVotes() {
        var tally = CommanderVote.tally(List.of(ALPHA, BRAVO), List.of(ALPHA));
        assertEquals(1, tally.get(ALPHA));
        assertEquals(0, tally.get(BRAVO));
    }

    @Test
    void tallyDropsVotesForNonCandidates() {
        var tally = CommanderVote.tally(List.of(ALPHA), List.of(ALPHA, OUTSIDER));
        assertEquals(1, tally.size());
        assertEquals(1, tally.get(ALPHA));
    }

    // ------------------------------------------------------------ строгое большинство

    @Test
    void strictMajorityOfEvenElectorateNeedsMoreThanHalf() {
        assertFalse(CommanderVote.strictMajority(2, 4));   // ровно половина — мало
        assertTrue(CommanderVote.strictMajority(3, 4));
        assertEquals(3, CommanderVote.votesNeeded(4));
    }

    @Test
    void strictMajorityOfOddElectorate() {
        assertFalse(CommanderVote.strictMajority(2, 5));
        assertTrue(CommanderVote.strictMajority(3, 5));
        assertEquals(3, CommanderVote.votesNeeded(5));
    }

    @Test
    void singleLeaderIsHisOwnMajority() {
        assertTrue(CommanderVote.strictMajority(1, 1));
        assertEquals(1, CommanderVote.votesNeeded(1));
    }

    @Test
    void emptyElectorateNeverHasMajority() {
        assertFalse(CommanderVote.strictMajority(0, 0));
        assertFalse(CommanderVote.strictMajority(5, 0));
    }

    // -------------------------------------------------------------- электорат снятия

    @Test
    void recallElectorateExcludesTheCommander() {
        // ALPHA — командир и при этом лидер отряда, но в электорат снятия не входит
        assertEquals(2, CommanderVote.recallElectorate(List.of(ALPHA, BRAVO, CHARLIE), ALPHA));
    }

    @Test
    void recallElectorateOfLoneLeaderCommanderIsEmpty() {
        // Единственный лидер онлайн — это сам командир: снимать некому
        assertEquals(0, CommanderVote.recallElectorate(List.of(ALPHA), ALPHA));
    }

    @Test
    void twoLeadersOneOfThemCommanderRecallPossibleByTheOther() {
        // ALPHA — командир, BRAVO — единственный другой лидер онлайн: электорат — 1,
        // и голоса BRAVO одного достаточно для строгого большинства.
        assertTrue(CommanderVote.recallPasses(List.of(BRAVO), List.of(ALPHA, BRAVO), ALPHA));
    }

    @Test
    void commanderCannotVoteForOwnRecall() {
        // Даже если голос командира каким-то образом попал в набор — в подсчёт он не идёт,
        // и снятия не происходит (второго голосующего нет).
        assertFalse(CommanderVote.recallPasses(List.of(ALPHA), List.of(ALPHA, BRAVO), ALPHA));
    }

    @Test
    void recallStillNeedsStrictMajorityOfTheRemainingLeaders() {
        // ALPHA — командир, электорат без него — 3 (BRAVO, CHARLIE, OUTSIDER):
        // одного голоса мало, двух — строгое большинство (2*2 > 3).
        assertFalse(CommanderVote.recallPasses(List.of(BRAVO),
                List.of(ALPHA, BRAVO, CHARLIE, OUTSIDER), ALPHA));
        assertTrue(CommanderVote.recallPasses(List.of(BRAVO, CHARLIE),
                List.of(ALPHA, BRAVO, CHARLIE, OUTSIDER), ALPHA));
    }
}
