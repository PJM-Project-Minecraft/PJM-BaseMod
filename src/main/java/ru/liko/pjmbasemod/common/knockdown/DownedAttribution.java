package ru.liko.pjmbasemod.common.knockdown;

import net.minecraft.world.damagesource.DamageSource;

import javax.annotation.Nullable;
import java.util.UUID;

/** Server-memory attribution, сохранённая между нокдауном и окончательной смертью. */
public record DownedAttribution(@Nullable UUID initialAttackerId, DamageSource initialSource,
                                @Nullable UUID finisherId, @Nullable DamageSource finisherSource) {

    public DownedAttribution finish(@Nullable UUID attackerId, DamageSource source) {
        return attackerId == null ? this
                : new DownedAttribution(initialAttackerId, initialSource, attackerId, source);
    }

    @Nullable
    public UUID effectiveAttackerId() {
        return finisherId != null ? finisherId : initialAttackerId;
    }

    public DamageSource effectiveSource() {
        return finisherSource != null ? finisherSource : initialSource;
    }
}
