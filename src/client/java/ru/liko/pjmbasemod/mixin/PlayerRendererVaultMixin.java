package ru.liko.pjmbasemod.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.client.parkour.VaultClient;
import ru.liko.pjmapi.api.animation.HumanoidPose;

/** Pitches the complete player model during a vault, keeping all limbs connected. */
@Mixin(PlayerRenderer.class)
public abstract class PlayerRendererVaultMixin {

    @Inject(
            method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V",
            at = @At("TAIL"))
    private void pjm$leanWholePlayer(AbstractClientPlayer player, PoseStack poseStack,
                                     float bob, float bodyYaw, float partialTick, float scale,
                                     CallbackInfo ci) {
        HumanoidPose pose = VaultClient.animationPose(player, partialTick);
        if (pose == null) return;
        // Vanilla already used bodyYaw. Replace only the rendered body direction with the
        // barrier normal; the entity and first-person camera remain mouse-controlled.
        poseStack.mulPose(Axis.YP.rotationDegrees(Mth.wrapDegrees(
                bodyYaw - pose.facingYaw())));
        poseStack.translate(0.0F, pose.rootY(), pose.backward());
        poseStack.mulPose(Axis.YP.rotationDegrees(pose.yaw()));
        poseStack.mulPose(Axis.XP.rotationDegrees(pose.pitch()));
        poseStack.mulPose(Axis.ZP.rotationDegrees(pose.roll()));
    }

}
