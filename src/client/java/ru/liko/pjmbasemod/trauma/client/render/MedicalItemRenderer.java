package ru.liko.pjmbasemod.trauma.client.render;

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
import ru.liko.pjmbasemod.trauma.Trauma;
import ru.liko.pjmbasemod.trauma.common.item.MedicalItem;

/** SBM renderer for bandages and tourniquets in hands, inventory and world. */
public final class MedicalItemRenderer extends BlockEntityWithoutLevelRenderer {
    public MedicalItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poseStack,
                             MultiBufferSource buffers, int packedLight, int packedOverlay) {
        if (!(stack.getItem() instanceof MedicalItem medical)) {
            return;
        }
        ResourceLocation modelLocation = ResourceLocation.fromNamespaceAndPath(
                Trauma.MODID, "geo/" + medical.getGeoId() + ".geo.json");
        BedrockModel model = MedicalModelCache.get(modelLocation);
        if (model == null) {
            return;
        }

        ResourceLocation texture = ResourceLocation.fromNamespaceAndPath(
                Trauma.MODID, "textures/item/" + medical.getGeoId() + ".png");
        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        model.applyPose(model.getBindPose());
        model.renderToBuffer(poseStack, buffers, RenderType.entityCutout(texture),
                BedrockModelRenderTypes.polyMeshCutout(texture), packedLight, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();
    }
}
