package ru.liko.pjmbasemod.client.renderer.item;

import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.item.MedkitItem;
import software.bernie.geckolib.model.GeoModel;

public final class MedkitItemModel extends GeoModel<MedkitItem> {
    @Override
    public ResourceLocation getModelResource(MedkitItem item) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "geo/item/medkit.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(MedkitItem item) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "textures/item/medkit.png");
    }

    @Override
    public ResourceLocation getAnimationResource(MedkitItem item) {
        return ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID,
                "animations/item/medkit.animation.json");
    }
}
