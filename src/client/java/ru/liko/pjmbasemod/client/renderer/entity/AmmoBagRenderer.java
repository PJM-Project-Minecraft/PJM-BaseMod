package ru.liko.pjmbasemod.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;

/** Летающая сумка БК: SBM-модель с прежним наклоном корпуса в полёте. */
public final class AmmoBagRenderer extends StaticBedrockEntityRenderer<AmmoBagEntity> {
    private static final ResourceLocation MODEL = id("geo/entity/ammo_bag.geo.json");
    private static final ResourceLocation TEXTURE = id("textures/entity/ammo_bag.png");
    private static final float FLIGHT_PITCH_DEGREES = -28.0F;

    public AmmoBagRenderer(EntityRendererProvider.Context context) {
        super(context, ignored -> MODEL, ignored -> TEXTURE);
    }

    @Override
    protected void applyTransform(AmmoBagEntity entity, float partialTick, PoseStack poseStack) {
        poseStack.mulPose(Axis.YP.rotationDegrees(-Mth.lerp(partialTick, entity.yRotO, entity.getYRot())));
        if (entity.isFlying()) poseStack.mulPose(Axis.XP.rotationDegrees(FLIGHT_PITCH_DEGREES));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path);
    }
}
