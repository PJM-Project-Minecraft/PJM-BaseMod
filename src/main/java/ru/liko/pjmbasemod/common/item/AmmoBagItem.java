package ru.liko.pjmbasemod.common.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagManager;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagRules;
import ru.liko.pjmbasemod.common.init.PjmItems;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/** Переносимая сумка, которую боец бросает по направлению взгляда. */
public final class AmmoBagItem extends Item implements GeoItem {

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public AmmoBagItem(Properties properties) {
        super(properties.durability(AmmoBagRules.MAX_USES));
    }

    public static int remainingUses(ItemStack stack) {
        return AmmoBagRules.remainingUsesFromDamage(stack.getDamageValue());
    }

    public static ItemStack stackWithRemainingUses(int remainingUses) {
        ItemStack stack = new ItemStack(PjmItems.AMMO_BAG.get());
        stack.setDamageValue(AmmoBagRules.damageForRemainingUses(remainingUses));
        return stack;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player rawPlayer, InteractionHand hand) {
        ItemStack stack = rawPlayer.getItemInHand(hand);
        if (level.isClientSide()) return InteractionResultHolder.sidedSuccess(stack, true);
        if (!(rawPlayer instanceof ServerPlayer player)
                || !AmmoBagManager.throwBag(player, remainingUses(stack))) {
            return InteractionResultHolder.fail(stack);
        }

        player.awardStat(Stats.ITEM_USED.get(this));
        if (!player.getAbilities().instabuild) stack.shrink(1);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.pjmbasemod.ammo_bag.desc")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.pjmbasemod.ammo_bag.uses", remainingUses(stack),
                AmmoBagRules.MAX_USES).withStyle(ChatFormatting.DARK_AQUA));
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
