package ru.liko.pjmbasemod.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class RallyRenderer extends GeoEntityRenderer<RallyEntity> {

    /** Поддон входит в комплект ралли и рисуется в его локальных координатах. */
    private final AmmoPalletRenderer ammoPalletRenderer;

    public RallyRenderer(EntityRendererProvider.Context context) {
        super(context, new RallyModel());
        this.ammoPalletRenderer = new AmmoPalletRenderer(context);
    }

    @Override
    public void render(RallyEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        poseStack.pushPose();
        float yaw = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.translate(0.0D, RallyHitboxes.RALLY_RENDER_OFFSET_Y, 0.0D);
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        poseStack.popPose();
        if (!entity.hasAmmoPallet()) return;

        // Смещение уже рассчитано сервером по свободной площадке и дано в мировых координатах.
        Vec3 offset = entity.ammoPalletOffset();
        poseStack.pushPose();
        poseStack.translate(offset.x, offset.y, offset.z);
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));
        ammoPalletRenderer.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        poseStack.popPose();
    }
}
