package ru.liko.pjmbasemod.common.stamina;

import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmragdoll.entity.RagdollEntity;

/** Server-authoritative continuous stamina cost for dragging a physical body. */
public final class RagdollDragStamina {

    /** One climb/vault cost is spread evenly across two seconds of active dragging. */
    private static final float TICKS_PER_FULL_COST = 40.0F;
    private static final double SEARCH_RADIUS = 8.0D;

    private RagdollDragStamina() {
    }

    public static void onPlayerTick(ServerPlayer player) {
        if (!RagdollEntity.isDragging(player)) {
            return;
        }

        RagdollEntity body = player.serverLevel().getEntitiesOfClass(RagdollEntity.class,
                player.getBoundingBox().inflate(SEARCH_RADIUS),
                candidate -> candidate.isGrabbedBy(player.getUUID())).stream().findFirst().orElse(null);
        if (body == null) {
            return;
        }

        // Start charging on this very first drag tick.  Splitting the same
        // two-second vault cost over 40 ticks keeps both the stamina bar and
        // the exhaustion point smooth instead of taking one large chunk.
        float perTick = (float) Config.getStaminaVaultCost() / TICKS_PER_FULL_COST;
        if (!StaminaService.trySpend(player, perTick)) {
            body.stopGrab(player.getUUID());
        }
    }
}
