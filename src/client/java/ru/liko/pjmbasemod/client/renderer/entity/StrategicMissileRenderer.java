package ru.liko.pjmbasemod.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.StrategicMissileEntity;

/** SBM-ракета: профиль по id и ориентация корпуса совпадают с прежним Geo-путём. */
public final class StrategicMissileRenderer extends StaticBedrockEntityRenderer<StrategicMissileEntity> {
    private static final String FALLBACK_ID = "kh_101";

    public StrategicMissileRenderer(EntityRendererProvider.Context context) {
        super(context, StrategicMissileRenderer::model, StrategicMissileRenderer::texture);
        this.shadowRadius = 0.0F;
    }

    @Override
    protected void applyTransform(StrategicMissileEntity entity, float partialTick, PoseStack poseStack) {
        poseStack.mulPose(Axis.YP.rotationDegrees(-Mth.lerp(partialTick, entity.yRotO, entity.getYRot())));
        poseStack.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partialTick, entity.xRotO, entity.getXRot())));
    }

    private static ResourceLocation model(StrategicMissileEntity entity) {
        return existing("geo/entity/missiles/" + safeId(entity) + ".geo.json",
                "geo/entity/missiles/" + FALLBACK_ID + ".geo.json");
    }

    private static ResourceLocation texture(StrategicMissileEntity entity) {
        return existing("textures/entity/missiles/" + safeId(entity) + ".png",
                "textures/entity/missiles/" + FALLBACK_ID + ".png");
    }

    private static ResourceLocation existing(String desired, String fallback) {
        ResourceLocation resource = id(desired);
        return Minecraft.getInstance().getResourceManager().getResource(resource).isPresent() ? resource : id(fallback);
    }

    private static String safeId(StrategicMissileEntity entity) {
        String value = entity.getMissileId();
        return value != null && value.matches("[a-z0-9_-]{1,64}") ? value : FALLBACK_ID;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path);
    }
}
