package ru.liko.pjmbasemod.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public final class AmmoBagRenderer extends GeoEntityRenderer<AmmoBagEntity> {
    public AmmoBagRenderer(EntityRendererProvider.Context context) {
        super(context, new AmmoBagModel());
    }

    @Override
    public void render(AmmoBagEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight) {
        poseStack.pushPose();
        float yaw = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        poseStack.popPose();
    }
}
