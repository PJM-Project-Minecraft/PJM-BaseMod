package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class HealthBarTextCacheTest {

    @Test
    void unchangedHealthReusesRenderedTextAcrossFrames() {
        HealthBarTextCache cache = new HealthBarTextCache();
        cache.update(120, 120);
        String readout = cache.readoutText();

        for (int frame = 0; frame < 10_000; frame++) {
            cache.update(120, 120);
            assertSame(readout, cache.readoutText());
        }
    }

    @Test
    void readoutUsesOneUnambiguousCurrentAndMaximumHealthLine() {
        HealthBarTextCache cache = new HealthBarTextCache();
        cache.update(120, 120);
        String previous = cache.readoutText();

        cache.update(87, 120);

        assertEquals("87 / 120 HP", cache.readoutText());
        assertNotSame(previous, cache.readoutText());
    }
}
