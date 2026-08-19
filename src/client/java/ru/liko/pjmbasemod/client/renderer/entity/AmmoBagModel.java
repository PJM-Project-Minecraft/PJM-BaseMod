package ru.liko.pjmbasemod.client.renderer.entity;

import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public final class AmmoBagModel extends DefaultedEntityGeoModel<AmmoBagEntity> {
    public AmmoBagModel() {
        super(ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "ammo_bag"));
    }
}
