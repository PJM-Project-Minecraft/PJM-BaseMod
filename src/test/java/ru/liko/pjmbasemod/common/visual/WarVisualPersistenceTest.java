package ru.liko.pjmbasemod.common.visual;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarVisualPersistenceTest {

    @Test
    void missingFieldDefaultsToEnabled() {
        assertTrue(WarVisualPersistence.decode(null));
    }

    @Test
    void explicitValuesSurviveDecoding() {
        assertTrue(WarVisualPersistence.decode(Boolean.TRUE));
        assertFalse(WarVisualPersistence.decode(Boolean.FALSE));
    }

    @Test
    void repeatedValueIsIdempotent() {
        assertFalse(WarVisualPersistence.changed(true, true));
        assertTrue(WarVisualPersistence.changed(true, false));
        assertFalse(WarVisualPersistence.changed(false, false));
    }
}
