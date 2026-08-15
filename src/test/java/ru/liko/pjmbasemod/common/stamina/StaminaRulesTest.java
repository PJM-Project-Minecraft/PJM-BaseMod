package ru.liko.pjmbasemod.common.stamina;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StaminaRulesTest {

    @Test
    void изменениеМаксимумаСохраняетДолюШкалы() {
        StaminaRules.State state = new StaminaRules.State(50f, 100f, 0, false);

        assertEquals(100f, StaminaRules.rebaseMax(state, 200f).value());
    }

    @Test
    void истощениеСнимаетсяТолькоПослеПорога() {
        StaminaRules.State exhausted = StaminaRules.spend(
                new StaminaRules.State(5f, 100f, 0, false), 10f, 30f);
        assertTrue(exhausted.exhausted());

        StaminaRules.State below = StaminaRules.tick(exhausted, 0f, 20f, 0, 30f);
        assertTrue(below.exhausted());
        StaminaRules.State recovered = StaminaRules.tick(below, 0f, 10f, 0, 30f);
        assertFalse(recovered.exhausted());
    }

    @Test
    void изменениеФлагаБлокировкиПрыжкаТребуетСинхронизации() {
        StaminaRules.SyncState sent = new StaminaRules.SyncState(50, true, true);
        StaminaRules.SyncState current = new StaminaRules.SyncState(50, true, false);

        assertTrue(StaminaRules.needsSync(sent, current));
        assertFalse(StaminaRules.needsSync(current, current));
    }

    @Test
    void процентВсегдаОграниченДиапазономПакета() {
        assertEquals(0, StaminaRules.percent(-10f, 100f));
        assertEquals(100, StaminaRules.percent(150f, 100f));
        assertEquals(100, StaminaRules.percent(0f, 0f));
    }
}
