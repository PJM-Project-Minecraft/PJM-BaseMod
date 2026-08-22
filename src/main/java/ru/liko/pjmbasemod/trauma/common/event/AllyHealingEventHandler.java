package ru.liko.pjmbasemod.trauma.common.event;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import ru.liko.pjmbasemod.trauma.Config;
import ru.liko.pjmbasemod.trauma.Trauma;
import ru.liko.pjmbasemod.trauma.common.item.MedicalItem;
import ru.liko.pjmbasemod.trauma.common.knockdown.KnockdownManager;
import ru.liko.pjmragdoll.api.PjmRagdollApi;

@EventBusSubscriber(modid = Trauma.MODID)
public class AllyHealingEventHandler {

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (event.isCanceled()) {
            return;
        }
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer healer)) {
            return;
        }
        ServerPlayer patient = event.getTarget() instanceof ServerPlayer target
                ? target : PjmRagdollApi.rider(event.getTarget());
        if (patient == null) {
            return;
        }
        if (patient == healer) {
            return;
        }

        ItemStack heldItem = healer.getMainHandItem();
        if (!(heldItem.getItem() instanceof MedicalItem medicalItem)) {
            return;
        }

        double maxDistance = Config.MEDICAL_MAX_DISTANCE.get();
        if (healer.distanceTo(patient) > maxDistance) {
            healer.displayClientMessage(Component.translatable("message.pjmbasemod.trauma.too_far"), true);
            event.setCanceled(true);
            return;
        }

        if (healer.getCooldowns().isOnCooldown(heldItem.getItem())) {
            event.setCanceled(true);
            return;
        }

        if (KnockdownManager.isDowned(patient)) {
            // A tourniquet stops bleeding but does not wake an incapacitated player.
            if (medicalItem.getMedicalType() != MedicalItem.MedicalType.BANDAGE) {
                event.setCanceled(true);
                healer.displayClientMessage(Component.translatable(
                        "message.pjmbasemod.knockdown.bandage_required"), true);
                return;
            }
            if (KnockdownManager.reviveWithItem(healer, patient)) {
                event.setCanceled(true);
                consumeAndAnimate(healer, heldItem);
            }
            return;
        }

        if (!medicalItem.canApplyTo(patient)) {
            return;
        }

        if (!medicalItem.applyTo(patient)) {
            return;
        }

        event.setCanceled(true);
        consumeAndAnimate(healer, heldItem);
    }

    private static void consumeAndAnimate(ServerPlayer healer, ItemStack heldItem) {
        var medicalItemForCooldown = heldItem.getItem();
        if (!healer.isCreative()) {
            heldItem.shrink(1);
        }
        healer.getCooldowns().addCooldown(medicalItemForCooldown, Config.MEDICAL_COOLDOWN.get());

        if (healer.isUsingItem()) {
            return;
        }
        ItemStack main = healer.getMainHandItem();
        if (!main.isEmpty() && main.getItem() instanceof MedicalItem) {
            MedicalItem.markAllyHealAnimation(main);
            healer.startUsingItem(InteractionHand.MAIN_HAND);
        } else {
            healer.swing(InteractionHand.MAIN_HAND, true);
        }
    }
}
