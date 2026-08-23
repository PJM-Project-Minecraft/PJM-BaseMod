package ru.liko.pjmbasemod.client.knockdown;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import ru.liko.pjmbasemod.client.input.ModKeyBindings;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.KnockdownCallPacket;
import ru.liko.pjmbasemod.common.network.packet.KnockdownRevivePacket;
import ru.liko.pjmbasemod.common.network.packet.KnockdownReviverPacket;
import ru.liko.pjmbasemod.common.network.packet.KnockdownSurrenderPacket;

/** Клиент отправляет только edge/keepalive intents; сервер владеет временем и целью. */
public final class KnockdownInputController {
    private static final int KEEPALIVE_INTERVAL_TICKS = 5;
    private static boolean surrenderHeld;
    private static boolean reviveHeld;
    private static int lastKeepaliveTick = Integer.MIN_VALUE / 2;

    private KnockdownInputController() {}

    public static void tick(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.getConnection() == null) {
            reset();
            return;
        }

        while (ModKeyBindings.CALL_MEDIC.consumeClick()) {
            if (ClientKnockdownState.downed()) PjmNetworking.sendToServer(KnockdownCallPacket.INSTANCE);
        }

        boolean surrenderNow = ClientKnockdownState.downed()
                && minecraft.screen == null && ModKeyBindings.SURRENDER.isDown();
        if (surrenderNow != surrenderHeld) {
            PjmNetworking.sendToServer(new KnockdownSurrenderPacket(surrenderNow));
            surrenderHeld = surrenderNow;
        }

        var reviver = ClientKnockdownState.reviver();
        boolean reviveNow = reviver.active() && minecraft.screen == null && physicalInteractionKey(minecraft);
        if (reviveNow) {
            if (!reviveHeld || minecraft.player.tickCount - lastKeepaliveTick >= KEEPALIVE_INTERVAL_TICKS) {
                PjmNetworking.sendToServer(new KnockdownRevivePacket(reviver.bodyEntityId(), true));
                lastKeepaliveTick = minecraft.player.tickCount;
            }
        } else if (reviveHeld || reviver.active()) {
            PjmNetworking.sendToServer(new KnockdownRevivePacket(reviver.bodyEntityId(), false));
            ClientKnockdownState.replaceReviver(KnockdownReviverPacket.empty());
        }
        reviveHeld = reviveNow;
    }

    public static void reset() {
        surrenderHeld = false;
        reviveHeld = false;
        lastKeepaliveTick = Integer.MIN_VALUE / 2;
    }

    private static boolean physicalInteractionKey(Minecraft minecraft) {
        // InteractionOverlay owns a fixed F key.  PJM-API intentionally
        // removed its old InteractionClient KeyMapping facade, so querying
        // that deleted mapping made BaseMod fail to compile after sync.
        return InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_F);
    }
}
