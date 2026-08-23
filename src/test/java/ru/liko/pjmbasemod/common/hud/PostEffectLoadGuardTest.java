package ru.liko.pjmbasemod.common.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ru.liko.pjmbasemod.common.hud.PostEffectLoadGuard.Effect.DAMAGE_BLUR;
import static ru.liko.pjmbasemod.common.hud.PostEffectLoadGuard.Effect.WAR_GRADE;
import static ru.liko.pjmbasemod.common.hud.PostEffectLoadGuard.Effect.WAR_HIT_BLUR;

class PostEffectLoadGuardTest {

    @Test
    void failedEffectIsAttemptedOnlyOnceUntilResourcesReload() {
        PostEffectLoadGuard guard = new PostEffectLoadGuard();

        assertTrue(guard.shouldAttempt(WAR_GRADE));
        guard.recordFailure(WAR_GRADE);

        for (int tick = 0; tick < 10_000; tick++) {
            assertFalse(guard.shouldAttempt(WAR_GRADE),
                    "health overlay must not retry a failed PostChain every client tick");
        }

        guard.onResourcesReloaded();
        assertTrue(guard.shouldAttempt(WAR_GRADE));
    }

    @Test
    void failureCacheIsBoundedToTheThreeKnownHealthEffects() {
        PostEffectLoadGuard guard = new PostEffectLoadGuard();

        guard.recordFailure(DAMAGE_BLUR);
        guard.recordFailure(WAR_GRADE);
        guard.recordFailure(WAR_HIT_BLUR);

        assertFalse(guard.shouldAttempt(DAMAGE_BLUR));
        assertFalse(guard.shouldAttempt(WAR_GRADE));
        assertFalse(guard.shouldAttempt(WAR_HIT_BLUR));
    }
}
