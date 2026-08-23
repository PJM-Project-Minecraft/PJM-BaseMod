package ru.liko.pjmbasemod.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.common.knockdown.KnockdownManager;

/**
 * Superb Warfare fires from its own C2S packets, bypassing vanilla item-use
 * events.  Reject those intents while the player's real body is ragdolled.
 */
@Mixin(targets = {
        "com.atsuishio.superbwarfare.network.message.send.FireKeyMessage",
        "com.atsuishio.superbwarfare.network.message.send.ShootMessage",
        "com.atsuishio.superbwarfare.network.message.send.MeleeAttackMessage",
        "com.atsuishio.superbwarfare.network.message.send.InteractMessage"
}, remap = false)
public abstract class SbwCombatKnockdownMixin {

    @Inject(method = "handler", at = @At("HEAD"), cancellable = true, remap = false)
    private void pjmbasemod$denyDownedAction(IPayloadContext context, CallbackInfo ci) {
        if (context.player() instanceof ServerPlayer player && KnockdownManager.isDowned(player)) {
            player.stopUsingItem();
            ci.cancel();
        }
    }
}
