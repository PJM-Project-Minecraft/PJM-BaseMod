package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.liko.pjmbasemod.client.parkour.VaultClient;

/** Applies a brief vault pose to the normal player model for every observing client. */
@Mixin(PlayerModel.class)
public abstract class PlayerModelVaultMixin<T extends LivingEntity> extends HumanoidModel<T> {

    @Shadow @Final public ModelPart leftSleeve;
    @Shadow @Final public ModelPart rightSleeve;
    @Shadow @Final public ModelPart leftPants;
    @Shadow @Final public ModelPart rightPants;

    public PlayerModelVaultMixin(ModelPart root) {
        super(root);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void pjm$poseVault(T entity, float limbSwing, float limbSwingAmount,
                               float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || ageInTicks == 0.0F) return;
        float partialTick = ageInTicks - (float) Math.floor(ageInTicks);
        float progress = VaultClient.animationProgress(player.getId(), partialTick);
        if (progress < 0.0F) return;
        // The renderer faces the body into the obstacle. Counter-rotate the neck by the
        // same delta so the animated head still follows the mouse-controlled look yaw.
        float travelYaw = VaultClient.animationTravelYaw(player.getId());
        if (player instanceof LocalPlayer localPlayer) {
            // Match the first-person clamp: the local head cannot rotate behind the body while
            // hands and torso are committed to the obstacle.
            this.head.yRot = (float) Math.toRadians(Mth.wrapDegrees(
                    VaultClient.traversalLookYaw(localPlayer) - travelYaw));
        } else {
            float vanillaBodyYaw = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
            this.head.yRot += (float) Math.toRadians(Mth.wrapDegrees(vanillaBodyYaw - travelYaw));
        }
        this.hat.copyFrom(this.head);
        if (VaultClient.isMantling(player.getId())) {
            poseMantle(player.getId(), progress, VaultClient.animationSwingSide(player.getId()));
            copyOuterLayers();
            return;
        }

        float plant = pulse(progress, 0.0F, 0.18F, 0.58F, 0.80F);
        float drive = pulse(progress, 0.10F, 0.30F, 0.44F, 0.62F);
        float leadClear = pulse(progress, 0.20F, 0.39F, 0.61F, 0.80F);
        float trailBack = pulse(progress, 0.12F, 0.30F, 0.40F, 0.58F);
        float trailClear = pulse(progress, 0.43F, 0.61F, 0.78F, 0.95F);
        float landing = pulse(progress, 0.72F, 0.82F, 0.90F, 1.0F);
        float side = VaultClient.animationSwingSide(player.getId());
        float handReach = VaultClient.animationHandReach(player.getId());
        float handTrail = VaultClient.animationHandTrail(player.getId());
        float transfer = phase(progress, 0.34F, 0.76F);
        // The renderer pitches the entire model. Keep the torso unrotated here so the
        // independently rooted vanilla legs stay visually joined to it.
        this.body.xRot = 0.0F;
        // Keep vanilla head yaw and pitch intact so the player's mouse look remains
        // visible during traversal instead of being damped by the procedural pose.
        // The arm opposite to the leg swing is the only one planted on the rail.  Its
        // rotation moves from forward to backward as the attached shoulder crosses the rail.
        float plantedAngle = -0.48F - 0.62F * handReach;
        float trailingAngle = 0.48F + 0.62F * handTrail;
        float supportArm = (plantedAngle + (trailingAngle - plantedAngle) * transfer)
                * plant + 0.20F * landing;
        float freeArm = -0.20F * plant - 0.38F * drive + 0.24F * trailClear
                + 0.16F * landing;
        float supportCounterRoll = -side * (0.12F + 0.48F * transfer) * plant;
        if (side > 0.0F) {
            this.leftArm.xRot = supportArm;
            this.leftArm.zRot = supportCounterRoll;
            this.rightArm.xRot = freeArm;
            this.rightArm.zRot = 0.12F * drive - 0.08F * trailClear;
        } else {
            this.rightArm.xRot = supportArm;
            this.rightArm.zRot = supportCounterRoll;
            this.leftArm.xRot = freeArm;
            this.leftArm.zRot = -0.12F * drive + 0.08F * trailClear;
        }
        // A speed vault is a scissor, not a synchronized two-leg tuck.  The leg on the
        // travel side clears the rail first; the other remains behind to preserve the
        // running silhouette and only then whips through for the landing.
        ModelPart leadLeg = side > 0.0F ? this.rightLeg : this.leftLeg;
        ModelPart trailLeg = side > 0.0F ? this.leftLeg : this.rightLeg;
        leadLeg.xRot = -0.98F * leadClear + 0.16F * landing;
        leadLeg.yRot = side * (0.10F * drive + 0.20F * leadClear);
        leadLeg.zRot = side * (0.16F * drive + 0.38F * leadClear - 0.10F * landing);
        trailLeg.xRot = 0.52F * trailBack - 0.84F * trailClear + 0.24F * landing;
        trailLeg.yRot = side * (0.06F * drive + 0.17F * trailClear);
        trailLeg.zRot = side * (0.05F * drive + 0.31F * trailClear - 0.08F * landing);
        copyOuterLayers();
    }

    private void poseMantle(int entityId, float progress, float side) {
        float reachIn = phase(progress, 0.0F, 0.18F);
        float pull = pulse(progress, 0.18F, 0.34F, 0.54F, 0.70F);
        float firstKnee = pulse(progress, 0.40F, 0.55F, 0.74F, 0.90F);
        float bothKnees = pulse(progress, 0.56F, 0.68F, 0.82F, 0.96F);
        float stand = phase(progress, 0.80F, 0.98F);
        float handHold = 1.0F - phase(progress, 0.86F, 0.98F);

        this.body.xRot = 0.0F;
        // Add the traversal motion to vanilla mouse-controlled head pitch. Head yaw is
        // deliberately untouched, allowing a full left/right look during the mantle.
        this.head.xRot += -0.10F * reachIn + 0.20F * pull
                + 0.13F * bothKnees - 0.13F * stand;
        // The initial angle is height-dependent: a two-block ledge requires an overhead
        // reach, while a 1.5-block ledge is contacted farther forward.  As the shoulders
        // rise, both hands remain on the edge until the final stand releases them.
        float contactPitch = VaultClient.mantleReachPitch(entityId);
        float shoulderRise = phase(progress, 0.20F, 0.72F);
        float plantedPitch = contactPitch + (-0.78F - contactPitch) * shoulderRise;
        float armPitch = reachIn * handHold * plantedPitch;
        this.rightArm.xRot = armPitch;
        this.leftArm.xRot = armPitch;
        this.rightArm.yRot = -0.05F * handHold;
        this.leftArm.yRot = 0.05F * handHold;
        this.rightArm.zRot = -0.09F * reachIn - 0.13F * pull;
        this.leftArm.zRot = 0.09F * reachIn + 0.13F * pull;

        ModelPart leadLeg = side > 0.0F ? this.rightLeg : this.leftLeg;
        ModelPart trailLeg = side > 0.0F ? this.leftLeg : this.rightLeg;
        leadLeg.xRot = -1.48F * firstKnee - 0.55F * bothKnees + 0.12F * stand;
        leadLeg.yRot = side * (0.10F * firstKnee + 0.05F * bothKnees);
        leadLeg.zRot = side * (0.18F * firstKnee + 0.08F * bothKnees);
        trailLeg.xRot = 0.28F * pull - 1.30F * bothKnees + 0.10F * stand;
        trailLeg.yRot = -side * 0.07F * bothKnees;
        trailLeg.zRot = -side * 0.12F * bothKnees;
    }

    private void copyOuterLayers() {
        this.rightSleeve.copyFrom(this.rightArm);
        this.leftSleeve.copyFrom(this.leftArm);
        this.rightPants.copyFrom(this.rightLeg);
        this.leftPants.copyFrom(this.leftLeg);
    }

    private static float phase(float progress, float start, float end) {
        float value = Math.max(0.0F, Math.min(1.0F, (progress - start) / (end - start)));
        return value * value * (3.0F - 2.0F * value);
    }

    private static float pulse(float progress, float riseStart, float riseEnd,
                               float fallStart, float fallEnd) {
        return phase(progress, riseStart, riseEnd) * (1.0F - phase(progress, fallStart, fallEnd));
    }
}
