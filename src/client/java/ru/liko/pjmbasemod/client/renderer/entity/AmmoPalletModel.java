package ru.liko.pjmbasemod.client.renderer.entity;

import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import software.bernie.geckolib.model.GeoModel;

/** Статичный поддон боеприпасов, визуально прикреплённый к точке сбора. */
public final class AmmoPalletModel extends GeoModel<RallyEntity> {

    private static final ResourceLocation MODEL = id("geo/entity/ammo_pallet.geo.json");
    private static final ResourceLocation TEXTURE = id("textures/entity/ammo_pallet.png");
    // RallyEntity уже владеет контроллером статичной анимации точки сбора.
    private static final ResourceLocation ANIMATION = id("animations/entity/rally_point.animation.json");

    @Override
    public ResourceLocation getModelResource(RallyEntity entity) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(RallyEntity entity) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(RallyEntity entity) {
        return ANIMATION;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, path);
    }
}
