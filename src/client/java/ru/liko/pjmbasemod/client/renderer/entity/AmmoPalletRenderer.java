package ru.liko.pjmbasemod.client.renderer.entity;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** Внутренний рендер поддона: отдельная сущность для него не нужна. */
final class AmmoPalletRenderer extends GeoEntityRenderer<RallyEntity> {

    AmmoPalletRenderer(EntityRendererProvider.Context context) {
        super(context, new AmmoPalletModel());
        this.shadowRadius = 0.0F;
    }
}
