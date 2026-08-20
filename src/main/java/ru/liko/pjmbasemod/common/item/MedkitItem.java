package ru.liko.pjmbasemod.common.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import ru.liko.pjmbasemod.common.medkit.MedkitManager;
import ru.liko.pjmbasemod.common.medkit.MedkitRules;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/** Не расходуемая аптечка медика: ЛКМ лечит союзника, ПКМ — самого медика. */
public final class MedkitItem extends Item implements GeoItem {

    private static final int USE_DURATION = 72_000;
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public MedkitItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player rawPlayer, InteractionHand hand) {
        ItemStack stack = rawPlayer.getItemInHand(hand);
        if (rawPlayer.getHealth() + 1.0e-4F >= rawPlayer.getMaxHealth()) {
            return InteractionResultHolder.fail(stack);
        }
        if (!level.isClientSide() && rawPlayer instanceof ServerPlayer medic
                && !MedkitManager.canStartSelfTreatment(medic, true)) {
            return InteractionResultHolder.fail(stack);
        }
        rawPlayer.startUsingItem(hand);
        if (!level.isClientSide()) rawPlayer.awardStat(Stats.ITEM_USED.get(this));
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity living, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide() || !(living instanceof ServerPlayer medic)
                || MedkitManager.isTreatingAlly(medic)) return;
        int elapsed = USE_DURATION - remainingUseDuration;
        if (elapsed <= 0 || elapsed % MedkitRules.HEAL_PULSE_TICKS != 0) return;
        if (!MedkitManager.healSelf(medic)) medic.stopUsingItem();
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return USE_DURATION;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.pjmbasemod.medkit.desc")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.pjmbasemod.medkit.hint.ally")
                .withStyle(ChatFormatting.DARK_AQUA));
        tooltip.add(Component.translatable("item.pjmbasemod.medkit.hint.self")
                .withStyle(ChatFormatting.DARK_AQUA));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // Статичная модель.
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
