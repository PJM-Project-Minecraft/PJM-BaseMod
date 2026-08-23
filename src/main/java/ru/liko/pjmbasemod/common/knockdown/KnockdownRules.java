package ru.liko.pjmbasemod.common.knockdown;

/** Чистые правила нокдауна. Не зависят от Minecraft и исполняются только над server snapshot. */
public final class KnockdownRules {

    private static final long TICKS_PER_SECOND = 20L;

    private KnockdownRules() {}

    public static DamageDecision decideDamage(DamageContext context) {
        if (context == null || !context.enabled() || !context.eligiblePhase()
                || context.creative() || context.spectator()) {
            return DamageDecision.IGNORE;
        }
        if (context.damage() < context.health()) {
            return DamageDecision.APPLY_DAMAGE;
        }
        if (context.cause() == LethalCause.VOID
                || context.cause() == LethalCause.COMMAND_KILL
                || context.cause() == LethalCause.VEHICLE_DESTRUCTION) {
            return DamageDecision.INSTANT_DEATH;
        }
        if (context.cause() == LethalCause.EXPLOSION
                && context.explosionDistance() <= Math.max(0.0D, context.instantExplosionRadius())) {
            return DamageDecision.INSTANT_DEATH;
        }
        if (context.damage() - context.health() >= Math.max(0.0F, context.overkillMargin())) {
            return DamageDecision.INSTANT_DEATH;
        }
        return DamageDecision.KNOCKDOWN;
    }

    public static long damagePenaltyTicks(float damage, double secondsPerPoint, int maxSeconds) {
        if (!(damage > 0.0F) || !(secondsPerPoint > 0.0D) || maxSeconds <= 0) {
            return 0L;
        }
        double seconds = Math.min(damage * secondsPerPoint, maxSeconds);
        return Math.max(0L, Math.round(seconds * TICKS_PER_SECOND));
    }

    public static boolean acceptRateLimitedEvent(long nowTick, Long lastAcceptedTick, long cooldownTicks) {
        return lastAcceptedTick == null
                || nowTick - lastAcceptedTick >= Math.max(0L, cooldownTicks);
    }

    public static boolean canStartDebugKnockdown(boolean alive, boolean spectator, boolean alreadyDowned) {
        return alive && !spectator && !alreadyDowned;
    }

    public static boolean shouldOfferReviveAction(boolean hasLivingPlayerRider) {
        return hasLivingPlayerRider;
    }

    public static boolean canReviveWith(ReviveItem item, boolean medic) {
        if (item == null) return false;
        return item == ReviveItem.BANDAGE || item == ReviveItem.MEDKIT && medic;
    }

    public static int remainingReviveItemCount(ReviveItem item, int count, boolean creative) {
        int safeCount = Math.max(0, count);
        if (creative || item != ReviveItem.BANDAGE) return safeCount;
        return Math.max(0, safeCount - 1);
    }

    public static boolean canSeeMarker(MarkerContext context) {
        if (context == null || !context.viewerAlive() || !context.sameDimension()
                || context.distance() > context.maxDistance()) {
            return false;
        }
        String viewerTeam = normalize(context.viewerTeam());
        String patientTeam = normalize(context.patientTeam());
        if (viewerTeam.isEmpty() || !viewerTeam.equals(patientTeam)) {
            return false;
        }
        boolean sameSquad = context.viewerSquad() >= 0
                && context.viewerSquad() == context.patientSquad();
        return context.viewerMedic() || sameSquad;
    }

    public static long reviveDurationTicks(boolean medic, int allySeconds, int medicSeconds) {
        int seconds = medic ? medicSeconds : allySeconds;
        return Math.max(1, seconds) * TICKS_PER_SECOND;
    }

    public static float progress(long nowTick, long startTick, long durationTicks) {
        if (durationTicks <= 0L) {
            return 1.0F;
        }
        double value = (nowTick - startTick) / (double) durationTicks;
        return (float) Math.max(0.0D, Math.min(1.0D, value));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public enum DamageDecision {
        IGNORE,
        APPLY_DAMAGE,
        KNOCKDOWN,
        INSTANT_DEATH
    }

    public enum LethalCause {
        ORDINARY,
        VOID,
        COMMAND_KILL,
        VEHICLE_DESTRUCTION,
        EXPLOSION
    }

    public enum ReviveItem {
        NONE,
        BANDAGE,
        TOURNIQUET,
        MEDKIT
    }

    public record DamageContext(boolean enabled, boolean eligiblePhase,
                                boolean creative, boolean spectator,
                                float health, float damage, LethalCause cause,
                                double explosionDistance, double instantExplosionRadius,
                                float overkillMargin) {
        public DamageContext {
            cause = cause == null ? LethalCause.ORDINARY : cause;
        }
    }

    public record MarkerContext(String viewerTeam, int viewerSquad,
                                boolean viewerMedic, boolean viewerAlive,
                                String patientTeam, int patientSquad,
                                boolean sameDimension, double distance,
                                double maxDistance) {}
}
