package ru.liko.pjmbasemod.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.NotebookEntity;

/** Терминал: статичная Bedrock-модель вместо GeoEntityRenderer. */
public class NotebookRenderer extends StaticBedrockEntityRenderer<NotebookEntity> {
    private static final ResourceLocation MODEL = id("geo/entity/notebook.geo.json");
    private static final ResourceLocation TEXTURE = id("textures/entity/notebook.png");

    public NotebookRenderer(EntityRendererProvider.Context context) {
        super(context, ignored -> MODEL, ignored -> TEXTURE);
    }

    @Override
    protected void applyTransform(NotebookEntity entity, float partialTick, PoseStack poseStack) {
        poseStack.mulPose(Axis.YP.rotationDegrees(-Mth.lerp(partialTick, entity.yRotO, entity.getYRot())));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path);
    }
}
