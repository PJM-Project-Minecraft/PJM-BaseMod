package ru.liko.pjmbasemod.mixin;

import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.client.gameplay.LocalPlayerShoot;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.liko.pjmbasemod.client.parkour.VaultClient;

/** Stops input, animation, sound and the outbound TaCZ packet while traversing. */
@Mixin(value = LocalPlayerShoot.class, remap = false)
public abstract class TaczTraversalClientShootMixin {

    @Shadow @Final private LocalPlayer player;

    @Inject(method = "shoot", at = @At("HEAD"), cancellable = true, remap = false)
    private void pjm$blockTraversalShot(CallbackInfoReturnable<ShootResult> cir) {
        if (VaultClient.isAnimating(this.player.getId())) {
            cir.setReturnValue(ShootResult.FORGE_EVENT_CANCEL);
        }
    }
}
