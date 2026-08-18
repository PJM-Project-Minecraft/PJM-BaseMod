package ru.liko.pjmbasemod.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.client.parkour.VaultClient;

/** Suppresses vanilla walking bob while the analytical traversal camera is active. */
@Mixin(GameRenderer.class)
public abstract class GameRendererTraversalMixin {

    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void pjm$disableTraversalBob(PoseStack poseStack, float partialTick, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player != null && minecraft.options.getCameraType().isFirstPerson()
                && VaultClient.isAnimating(player.getId())) ci.cancel();
    }
}
