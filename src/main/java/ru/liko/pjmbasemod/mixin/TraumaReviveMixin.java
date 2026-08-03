package ru.liko.pjmbasemod.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.common.rank.RankService;

/**
 * XP медику за подъём сокомандника из нока (мод Trauma).
 *
 * <p>Точка входа одна: и ПКМ по нок-регдоллу, и лечение союзника медпредметом сходятся в
 * {@code KnockdownManager.reviveWithItem}. Мишень задана строкой — Trauma не на compile classpath
 * (мягкая зависимость, конфиг {@code pjmbasemod.trauma.mixins.json} с {@code required=false}).</p>
 */
@Mixin(targets = "ru.liko.trauma.common.knockdown.KnockdownManager", remap = false)
public class TraumaReviveMixin {

    @Inject(method = "reviveWithItem", at = @At("RETURN"), remap = false)
    private static void pjm$rewardRevive(ServerPlayer medic, ServerPlayer patient,
                                         CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(cir.getReturnValue())) {
            RankService.handleRevive(medic, patient);
        }
    }
}
