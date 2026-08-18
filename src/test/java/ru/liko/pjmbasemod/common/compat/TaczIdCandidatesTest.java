package ru.liko.pjmbasemod.common.compat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TaczIdCandidatesTest {

    @Test
    void doesNotRewriteAnItemFromAnotherModToTacz() {
        String rpgRocket = "superbwarfare:rpg_7";

        assertEquals(List.of(rpgRocket), TaczIdCandidates.forConfigured(rpgRocket));
    }

    @Test
    void acceptsLegacyAndUnderscoredTaczGunIds() {
        assertEquals(List.of(
                        "superbwarfare:ak_47", "tacz:ak47"),
                TaczIdCandidates.forConfigured("superbwarfare:ak_47"));
        assertEquals(List.of(
                        "tacz:rpg_7", "tacz:rpg7"),
                TaczIdCandidates.forConfigured("tacz:rpg_7"));
    }
}
