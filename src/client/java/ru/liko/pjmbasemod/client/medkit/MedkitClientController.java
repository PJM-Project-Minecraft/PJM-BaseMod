package ru.liko.pjmbasemod.client.medkit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.client.event.InputEvent;
import ru.liko.pjmbasemod.common.init.PjmItems;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.MedkitUsePacket;

/** Клиентский ввод Squad-аптечки: удержание ЛКМ на раненом союзнике. */
public final class MedkitClientController {

    private static final int KEEPALIVE_INTERVAL_TICKS = 5;

    private static int activeTargetId = -1;
    private static int lastKeepaliveTick = -KEEPALIVE_INTERVAL_TICKS;
    private static boolean allyUseAnimation;

    private MedkitClientController() {}

    public static void tick(Minecraft minecraft) {
        LocalPlayer medic = minecraft.player;
        if (medic == null) {
            reset(false);
            return;
        }

        int targetId = resolveTarget(minecraft, medic);
        if (targetId != activeTargetId) {
            if (activeTargetId >= 0) {
                PjmNetworking.sendToServer(new MedkitUsePacket(activeTargetId, false));
            }
            activeTargetId = targetId;
            lastKeepaliveTick = medic.tickCount - KEEPALIVE_INTERVAL_TICKS;
        }

        if (activeTargetId < 0) {
            stopAnimation(medic);
            return;
        }

        if (!allyUseAnimation) {
            medic.startUsingItem(InteractionHand.MAIN_HAND);
            allyUseAnimation = true;
        }
        if (medic.tickCount - lastKeepaliveTick >= KEEPALIVE_INTERVAL_TICKS) {
            PjmNetworking.sendToServer(new MedkitUsePacket(activeTargetId, true));
            lastKeepaliveTick = medic.tickCount;
        }
    }

    /** Отменяет ванильный удар: ЛКМ с аптечкой является только медицинским действием. */
    public static void interceptAttack(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!event.isAttack() || minecraft.player == null
                || !minecraft.player.getMainHandItem().is(PjmItems.MEDKIT.get())) return;
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    public static void reset(boolean notifyServer) {
        Minecraft minecraft = Minecraft.getInstance();
        if (notifyServer && activeTargetId >= 0 && minecraft.getConnection() != null) {
            PjmNetworking.sendToServer(new MedkitUsePacket(activeTargetId, false));
        }
        if (minecraft.player != null) stopAnimation(minecraft.player);
        activeTargetId = -1;
        lastKeepaliveTick = -KEEPALIVE_INTERVAL_TICKS;
        allyUseAnimation = false;
    }

    private static int resolveTarget(Minecraft minecraft, LocalPlayer medic) {
        if (minecraft.screen != null || !minecraft.options.keyAttack.isDown()
                || minecraft.options.keyUse.isDown()
                || !medic.isAlive() || medic.isSpectator()
                || !medic.getMainHandItem().is(PjmItems.MEDKIT.get())
                || !(minecraft.hitResult instanceof EntityHitResult hit)
                || !(hit.getEntity() instanceof Player patient)
                || patient == medic || !patient.isAlive() || patient.isSpectator()
                || patient.getHealth() + 1.0e-4F >= patient.getMaxHealth()
                || medic.getTeam() == null || patient.getTeam() == null
                || !medic.getTeam().getName().equals(patient.getTeam().getName())) {
            return -1;
        }
        return patient.getId();
    }

    private static void stopAnimation(LocalPlayer medic) {
        if (!allyUseAnimation) return;
        if (medic.isUsingItem() && medic.getUsedItemHand() == InteractionHand.MAIN_HAND
                && medic.getUseItem().is(PjmItems.MEDKIT.get())) {
            medic.stopUsingItem();
        }
        allyUseAnimation = false;
    }
}
