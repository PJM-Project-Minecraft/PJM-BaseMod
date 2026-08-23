package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class HealthBarTextCacheTest {

    @Test
    void unchangedHealthReusesRenderedTextAcrossFrames() {
        HealthBarTextCache cache = new HealthBarTextCache();
        cache.update(20, 20);
        String healthText = cache.healthText();
        String maxHealthText = cache.maxHealthText();

        for (int frame = 0; frame < 10_000; frame++) {
            cache.update(20, 20);
            assertSame(healthText, cache.healthText());
            assertSame(maxHealthText, cache.maxHealthText());
        }
    }

    @Test
    void onlyChangedValueRebuildsItsText() {
        HealthBarTextCache cache = new HealthBarTextCache();
        cache.update(20, 20);
        String previousHealth = cache.healthText();
        String previousMax = cache.maxHealthText();

        cache.update(19, 20);

        assertEquals("19", cache.healthText());
        assertEquals("/20", cache.maxHealthText());
        assertNotSame(previousHealth, cache.healthText());
        assertSame(previousMax, cache.maxHealthText());
    }
}
