package ru.liko.pjmbasemod.common.knockdown;

import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.common.item.MedkitItem;
import ru.liko.pjmbasemod.trauma.common.item.MedicalItem;

/** Единая классификация предметов поднятия для клиентской подсказки и сервера. */
public final class KnockdownReviveItems {

    private KnockdownReviveItems() {}

    public static boolean canRevive(ItemStack stack, boolean medic) {
        return KnockdownRules.canReviveWith(classify(stack), medic);
    }

    public static void consumeAfterRevive(ItemStack stack, boolean creative) {
        if (stack == null || stack.isEmpty()) return;
        stack.setCount(KnockdownRules.remainingReviveItemCount(
                classify(stack), stack.getCount(), creative));
    }

    private static KnockdownRules.ReviveItem classify(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return KnockdownRules.ReviveItem.NONE;
        if (stack.getItem() instanceof MedkitItem) return KnockdownRules.ReviveItem.MEDKIT;
        if (stack.getItem() instanceof MedicalItem medical) {
            return switch (medical.getMedicalType()) {
                case BANDAGE -> KnockdownRules.ReviveItem.BANDAGE;
                case TOURNIQUET -> KnockdownRules.ReviveItem.TOURNIQUET;
            };
        }
        return KnockdownRules.ReviveItem.NONE;
    }
}
