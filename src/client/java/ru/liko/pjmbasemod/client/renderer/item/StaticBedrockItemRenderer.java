package ru.liko.pjmbasemod.client.renderer.item;

import com.github.mcmodderanchor.simplebedrockmodel.v1.client.renderer.BedrockModelRenderTypes;
import com.github.mcmodderanchor.simplebedrockmodel.v1.common.model.BedrockModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.client.renderer.BedrockModelCache;

/** Статичная SBM-модель предмета во всех display contexts. */
abstract class StaticBedrockItemRenderer extends BlockEntityWithoutLevelRenderer {
    private final ResourceLocation modelLocation;
    private final ResourceLocation textureLocation;

    protected StaticBedrockItemRenderer(ResourceLocation modelLocation, ResourceLocation textureLocation) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.modelLocation = modelLocation;
        this.textureLocation = textureLocation;
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poseStack,
            MultiBufferSource buffers, int packedLight, int packedOverlay) {
        BedrockModel model = BedrockModelCache.get(modelLocation);
        if (model == null) return;
        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        model.applyPose(model.getBindPose());
        model.renderToBuffer(poseStack, buffers, RenderType.entityCutout(textureLocation),
                BedrockModelRenderTypes.polyMeshCutout(textureLocation), packedLight, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();
    }
}
