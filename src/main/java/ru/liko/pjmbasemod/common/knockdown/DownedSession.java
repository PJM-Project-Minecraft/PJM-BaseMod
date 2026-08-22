package ru.liko.pjmbasemod.common.knockdown;

import java.util.Objects;
import java.util.UUID;

/** Один server-owned state aggregate раненого игрока. */
public final class DownedSession {

    private final UUID playerId;
    private final UUID bodyId;
    private final long downedAtTick;
    private long endTick;
    private Phase phase = Phase.DOWNED;
    private boolean medicCalled;
    private long lastMedicCallTick = Long.MIN_VALUE;
    private UUID reviverId;
    private long reviveStartedTick = -1L;
    private long reviveDurationTicks;
    private long surrenderStartedTick = -1L;

    private DownedSession(UUID playerId, UUID bodyId, long downedAtTick, long endTick) {
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.bodyId = Objects.requireNonNull(bodyId, "bodyId");
        this.downedAtTick = downedAtTick;
        this.endTick = Math.max(downedAtTick, endTick);
    }

    public static DownedSession start(UUID playerId, UUID bodyId, long downedAtTick, long endTick) {
        return new DownedSession(playerId, bodyId, downedAtTick, endTick);
    }

    public boolean callMedic(long nowTick, long cooldownTicks) {
        if (lastMedicCallTick != Long.MIN_VALUE
                && nowTick - lastMedicCallTick < Math.max(0L, cooldownTicks)) {
            return false;
        }
        medicCalled = true;
        lastMedicCallTick = nowTick;
        return true;
    }

    public boolean beginRevive(UUID candidateId, long nowTick, long durationTicks) {
        if (candidateId == null) {
            return false;
        }
        if (phase == Phase.REVIVING) {
            return candidateId.equals(reviverId);
        }
        phase = Phase.REVIVING;
        reviverId = candidateId;
        reviveStartedTick = nowTick;
        reviveDurationTicks = Math.max(1L, durationTicks);
        cancelSurrender();
        return true;
    }

    public boolean cancelRevive(UUID candidateId) {
        if (phase != Phase.REVIVING || !Objects.equals(candidateId, reviverId)) {
            return false;
        }
        phase = Phase.DOWNED;
        reviverId = null;
        reviveStartedTick = -1L;
        reviveDurationTicks = 0L;
        return true;
    }

    public float reviveProgress(long nowTick) {
        return phase == Phase.REVIVING
                ? KnockdownRules.progress(nowTick, reviveStartedTick, reviveDurationTicks)
                : 0.0F;
    }

    public boolean reviveComplete(long nowTick) {
        return phase == Phase.REVIVING && reviveProgress(nowTick) >= 1.0F;
    }

    public boolean beginSurrender(long nowTick, long unlockTick) {
        if (phase != Phase.DOWNED || nowTick < unlockTick) {
            return false;
        }
        if (surrenderStartedTick < 0L) {
            surrenderStartedTick = nowTick;
        }
        return true;
    }

    public void cancelSurrender() {
        surrenderStartedTick = -1L;
    }

    public boolean surrenderComplete(long nowTick, long holdTicks) {
        return phase == Phase.DOWNED && surrenderStartedTick >= 0L
                && nowTick - surrenderStartedTick >= Math.max(1L, holdTicks);
    }

    public void shortenBleedOut(long nowTick, long penaltyTicks) {
        endTick = Math.max(nowTick, endTick - Math.max(0L, penaltyTicks));
    }

    public UUID playerId() { return playerId; }
    public UUID bodyId() { return bodyId; }
    public long downedAtTick() { return downedAtTick; }
    public long endTick() { return endTick; }
    public Phase phase() { return phase; }
    public boolean medicCalled() { return medicCalled; }
    public long lastMedicCallTick() { return lastMedicCallTick; }
    public UUID reviverId() { return reviverId; }
    public long reviveStartedTick() { return reviveStartedTick; }
    public long reviveDurationTicks() { return reviveDurationTicks; }
    public long surrenderStartedTick() { return surrenderStartedTick; }

    public enum Phase {
        DOWNED,
        REVIVING
    }
}
