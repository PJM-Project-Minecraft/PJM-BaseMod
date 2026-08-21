package ru.liko.pjmbasemod.client.renderer.entity;

import com.github.mcmodderanchor.simplebedrockmodel.v1.client.renderer.BedrockModelRenderTypes;
import com.github.mcmodderanchor.simplebedrockmodel.v1.common.model.BedrockModel;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.function.Function;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import ru.liko.pjmbasemod.client.renderer.BedrockModelCache;

/** Общий SBM-рендер статичных entity-моделей BaseMod. */
abstract class StaticBedrockEntityRenderer<T extends Entity> extends EntityRenderer<T> {
    private final Function<T, ResourceLocation> model;
    private final Function<T, ResourceLocation> texture;

    protected StaticBedrockEntityRenderer(EntityRendererProvider.Context context,
            Function<T, ResourceLocation> model, Function<T, ResourceLocation> texture) {
        super(context);
        this.model = model;
        this.texture = texture;
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return this.texture.apply(entity);
    }

    @Override
    public void render(T entity, float entityYaw, float partialTick, PoseStack poseStack,
            MultiBufferSource buffers, int packedLight) {
        BedrockModel bedrock = shouldRenderModel(entity) ? BedrockModelCache.get(this.model.apply(entity)) : null;
        if (bedrock != null) {
            poseStack.pushPose();
            applyTransform(entity, partialTick, poseStack);
            bedrock.applyPose(bedrock.getBindPose());
            ResourceLocation skin = getTextureLocation(entity);
            bedrock.renderToBuffer(poseStack, buffers, RenderType.entityCutout(skin),
                    BedrockModelRenderTypes.polyMeshCutout(skin), packedLight, OverlayTexture.NO_OVERLAY);
            poseStack.popPose();
        }
        super.render(entity, entityYaw, partialTick, poseStack, buffers, packedLight);
    }

    protected void applyTransform(T entity, float partialTick, PoseStack poseStack) {
    }

    /** Subclasses may render an alternate model while retaining the normal entity renderer tail. */
    protected boolean shouldRenderModel(T entity) {
        return true;
    }
}
