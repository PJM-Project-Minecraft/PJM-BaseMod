package ru.liko.pjmbasemod.client.renderer.entity;

import com.github.mcmodderanchor.simplebedrockmodel.v1.client.renderer.BedrockModelRenderTypes;
import com.github.mcmodderanchor.simplebedrockmodel.v1.common.model.BedrockModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.renderer.BedrockModelCache;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;

/** Ралли и его поддон БК на SBM; серверные OBB и размещение не меняются. */
public class RallyRenderer extends StaticBedrockEntityRenderer<RallyEntity> {
    private static final ResourceLocation MODEL = id("geo/entity/rally_point.geo.json");
    private static final ResourceLocation TEXTURE = id("textures/entity/rally_point.png");
    private static final ResourceLocation PALLET_MODEL = id("geo/entity/ammo_pallet.geo.json");
    private static final ResourceLocation PALLET_TEXTURE = id("textures/entity/ammo_pallet.png");

    public RallyRenderer(EntityRendererProvider.Context context) {
        super(context, ignored -> MODEL, ignored -> TEXTURE);
    }

    @Override
    protected boolean shouldRenderModel(RallyEntity entity) {
        return !entity.isStandaloneAmmoPallet();
    }

    @Override
    protected void applyTransform(RallyEntity entity, float partialTick, PoseStack poseStack) {
        poseStack.translate(0.0D, RallyHitboxes.RALLY_RENDER_OFFSET_Y, 0.0D);
        poseStack.mulPose(Axis.YP.rotationDegrees(-Mth.lerp(partialTick, entity.yRotO, entity.getYRot())));
    }

    @Override
    public void render(RallyEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
            MultiBufferSource buffers, int packedLight) {
        if (entity.isStandaloneAmmoPallet()) {
            renderAmmoPallet(entity, partialTick, poseStack, buffers, packedLight, Vec3.ZERO);
            super.render(entity, entityYaw, partialTick, poseStack, buffers, packedLight);
            return;
        }
        super.render(entity, entityYaw, partialTick, poseStack, buffers, packedLight);
        if (!entity.hasAmmoPallet()) return;

        renderAmmoPallet(entity, partialTick, poseStack, buffers, packedLight, entity.ammoPalletOffset());
    }

    private static void renderAmmoPallet(RallyEntity entity, float partialTick, PoseStack poseStack,
            MultiBufferSource buffers, int packedLight, Vec3 offset) {
        BedrockModel pallet = BedrockModelCache.get(PALLET_MODEL);
        if (pallet == null) return;
        float yaw = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.pushPose();
        poseStack.translate(offset.x, offset.y, offset.z);
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));
        pallet.applyPose(pallet.getBindPose());
        pallet.renderToBuffer(poseStack, buffers, RenderType.entityCutout(PALLET_TEXTURE),
                BedrockModelRenderTypes.polyMeshCutout(PALLET_TEXTURE), packedLight, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path);
    }
}
