package ru.liko.pjmbasemod.client.renderer.entity;

import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * GeckoLib-модель точки сбора. Авто-резолвит ресурсы по пути {@code pjmbasemod:rally_point}:
 * geo/entity/rally_point.geo.json, textures/entity/rally_point.png,
 * animations/entity/rally_point.animation.json.
 */
public class RallyModel extends DefaultedEntityGeoModel<RallyEntity> {

    public RallyModel() {
        super(ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "rally_point"));
    }
}
