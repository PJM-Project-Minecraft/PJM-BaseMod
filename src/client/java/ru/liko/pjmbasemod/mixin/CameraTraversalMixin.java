package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.client.parkour.VaultClient;

/** Restores mouse look during traversal; camera position itself comes from PJM-API. */
@Mixin(Camera.class)
public abstract class CameraTraversalMixin {

    @Inject(method = "setup", at = @At("TAIL"))
    private void pjm$smoothTraversalCamera(BlockGetter level, Entity entity, boolean detached,
                                           boolean mirrored, float partialTick, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (detached || !(entity instanceof LocalPlayer player)
                || player != minecraft.player || !minecraft.options.getCameraType().isFirstPerson()) return;

        // Camera.setup normally copies the entity rotation.  Position reconciliation from the
        // integrated server can overwrite that entity rotation during a traversal, so restore
        // the look recorded directly from the mouse instead.
        if (VaultClient.isAnimating(player.getId())) {
            ((CameraTraversalAccessor) this).pjm$setTraversalRotation(
                    VaultClient.traversalLookYaw(player), VaultClient.traversalLookPitch(player));
        }
    }
}
