package ru.liko.pjmbasemod.client.renderer.item;

import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.item.AmmoBagItem;
import software.bernie.geckolib.model.GeoModel;

public final class AmmoBagItemModel extends GeoModel<AmmoBagItem> {
    @Override
    public ResourceLocation getModelResource(AmmoBagItem item) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "geo/entity/ammo_bag.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(AmmoBagItem item) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/entity/ammo_bag.png");
    }

    @Override
    public ResourceLocation getAnimationResource(AmmoBagItem item) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID,
                "animations/entity/ammo_bag.animation.json");
    }
}
