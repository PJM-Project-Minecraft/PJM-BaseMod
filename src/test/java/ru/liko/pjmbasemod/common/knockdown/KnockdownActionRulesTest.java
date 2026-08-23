package ru.liko.pjmbasemod.common.knockdown;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KnockdownActionRulesTest {

    @Test
    void обычныйСоюзникРеанимируетДесятьСекундАМедикШесть() {
        assertEquals(200L, KnockdownRules.reviveDurationTicks(false, 10, 6));
        assertEquals(120L, KnockdownRules.reviveDurationTicks(true, 10, 6));
    }

    @Test
    void прогрессОграничиваетсяДиапазономОтНуляДоЕдиницы() {
        assertEquals(0.0F, KnockdownRules.progress(99L, 100L, 20L));
        assertEquals(0.5F, KnockdownRules.progress(110L, 100L, 20L));
        assertEquals(1.0F, KnockdownRules.progress(125L, 100L, 20L));
    }
}
