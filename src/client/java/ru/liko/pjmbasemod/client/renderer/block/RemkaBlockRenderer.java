package ru.liko.pjmbasemod.client.renderer.block;

import com.github.mcmodderanchor.simplebedrockmodel.v1.client.renderer.BedrockModelRenderTypes;
import com.github.mcmodderanchor.simplebedrockmodel.v1.common.model.BedrockModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.renderer.BedrockModelCache;
import ru.liko.pjmbasemod.common.block.RemkaBlock;
import ru.liko.pjmbasemod.common.blockentity.RemkaBlockEntity;

/** SBM-рендер ремонтной станции с прежней подписью и расширенным culling box. */
public class RemkaBlockRenderer implements BlockEntityRenderer<RemkaBlockEntity> {
    private static final ResourceLocation MODEL = id("geo/block/remka.geo.json");
    private static final ResourceLocation TEXTURE = id("textures/block/remka.png");
    private static final float LABEL_HEIGHT = 3.8F;
    private static final double LABEL_MAX_DISTANCE_SQR = 32.0 * 32.0;

    public RemkaBlockRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public AABB getRenderBoundingBox(RemkaBlockEntity blockEntity) {
        return new AABB(blockEntity.getBlockPos()).inflate(RemkaBlock.RADIUS)
                .expandTowards(0.0, LABEL_HEIGHT + 1.0, 0.0);
    }

    @Override
    public void render(RemkaBlockEntity blockEntity, float partialTick, PoseStack poseStack,
            MultiBufferSource buffers, int packedLight, int packedOverlay) {
        BedrockModel model = BedrockModelCache.get(MODEL);
        if (model != null) {
            poseStack.pushPose();
            poseStack.translate(0.5F, 0.0F, 0.5F);
            poseStack.mulPose(Axis.YP.rotationDegrees(-blockEntity.getBlockState()
                    .getValue(RemkaBlock.FACING).toYRot()));
            poseStack.translate(-0.5F, 0.0F, -0.5F);
            model.applyPose(model.getBindPose());
            model.renderToBuffer(poseStack, buffers, RenderType.entityCutout(TEXTURE),
                    BedrockModelRenderTypes.polyMeshCutout(TEXTURE), packedLight, OverlayTexture.NO_OVERLAY);
            poseStack.popPose();
        }
        renderLabel(blockEntity, poseStack, buffers, packedLight);
    }

    private static void renderLabel(RemkaBlockEntity blockEntity, PoseStack poseStack,
            MultiBufferSource buffers, int packedLight) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.player.blockPosition().distSqr(blockEntity.getBlockPos())
                > LABEL_MAX_DISTANCE_SQR) return;
        Font font = minecraft.font;
        Component label = Component.translatable("block.pjmbasemod.remka");
        poseStack.pushPose();
        poseStack.translate(0.5F, LABEL_HEIGHT, 0.5F);
        poseStack.mulPose(minecraft.getEntityRenderDispatcher().cameraOrientation());
        poseStack.scale(-0.025F, -0.025F, 0.025F);
        int background = (int) (minecraft.options.getBackgroundOpacity(0.25F) * 255.0F) << 24;
        font.drawInBatch(label, -font.width(label) / 2.0F, 0.0F, 0xFFFFFF, false, poseStack.last().pose(),
                buffers, Font.DisplayMode.NORMAL, background, packedLight);
        poseStack.popPose();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path);
    }
}
