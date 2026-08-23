package ru.liko.pjmbasemod.common.hud;

import java.util.EnumSet;

/**
 * Bounded failure cache for the three health/war PostChains.
 * A broken resource is tried once and becomes eligible again only after a resource reload.
 */
public final class PostEffectLoadGuard {
    private final EnumSet<Effect> failedEffects = EnumSet.noneOf(Effect.class);

    public boolean shouldAttempt(Effect effect) {
        return !failedEffects.contains(effect);
    }

    public void recordFailure(Effect effect) {
        failedEffects.add(effect);
    }

    public void onResourcesReloaded() {
        failedEffects.clear();
    }

    public enum Effect {
        DAMAGE_BLUR,
        WAR_GRADE,
        WAR_HIT_BLUR
    }
}
