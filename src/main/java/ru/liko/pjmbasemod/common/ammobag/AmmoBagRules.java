package ru.liko.pjmbasemod.common.ammobag;

import java.util.UUID;

/** Чистые правила сумки с боеприпасами, не зависящие от Minecraft. */
public final class AmmoBagRules {

    public static final int MAX_USES = 5;
    public static final int HIT_POINTS = 3;
    public static final int MAX_DEPLOYED_BAGS = 3;
    public static final long INACTIVITY_TIMEOUT_TICKS = 3L * 60L * 20L;

    private AmmoBagRules() {}

    public static int clampUses(int uses) {
        return Math.max(0, Math.min(MAX_USES, uses));
    }

    public static int consumeUse(int uses, int replenished) {
        return replenished > 0 ? Math.max(0, clampUses(uses) - 1) : clampUses(uses);
    }

    public static boolean sameTeam(String playerTeam, String bagTeam) {
        return playerTeam != null && !playerTeam.isBlank() && playerTeam.equals(bagTeam);
    }

    public static boolean isOwner(UUID playerId, UUID ownerId) {
        return playerId != null && playerId.equals(ownerId);
    }

    public static boolean shouldSettle(boolean onGround, double verticalSpeed) {
        return onGround && verticalSpeed <= 0.0D;
    }

    public static boolean canDeploy(int deployedBags) {
        return deployedBags >= 0 && deployedBags < MAX_DEPLOYED_BAGS;
    }

    public static boolean hasTimedOut(long lastInteractionTick, long nowTick) {
        return lastInteractionTick >= 0L && nowTick >= lastInteractionTick
                && nowTick - lastInteractionTick >= INACTIVITY_TIMEOUT_TICKS;
    }

    public static int damageForRemainingUses(int remainingUses) {
        return MAX_USES - clampUses(remainingUses);
    }

    public static int remainingUsesFromDamage(int damage) {
        return clampUses(MAX_USES - Math.max(0, damage));
    }
}
