package ru.liko.pjmbasemod.common.rally;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RallyAudioRulesTest {

    @Test
    void ambientSoundBelongsOnlyToRallyPoint() {
        assertTrue(RallyAudioRules.hasAmbientSound(false));
        assertFalse(RallyAudioRules.hasAmbientSound(true));
    }
}
