package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.client.parkour.VaultClient;

/** Removes crouch from the movement packet before the local player consumes its input. */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputTraversalMixin {

    @Inject(method = "tick", at = @At("TAIL"))
    private void pjm$blockTraversalCrouch(boolean slowDown, float slowDownFactor, CallbackInfo ci) {
        if (VaultClient.blocksCrouching(Minecraft.getInstance().player)) {
            ((Input) (Object) this).shiftKeyDown = false;
        }
    }
}
