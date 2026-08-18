package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.client.parkour.VaultClient;

/** Records mouse look before any server position correction can replace entity rotation. */
@Mixin(Entity.class)
public abstract class EntityTraversalMixin {

    @Inject(method = "turn", at = @At("TAIL"))
    private void pjm$rememberTraversalMouseLook(double yawDelta, double pitchDelta, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player) {
            VaultClient.rememberMouseLook(player);
        }
    }
}
