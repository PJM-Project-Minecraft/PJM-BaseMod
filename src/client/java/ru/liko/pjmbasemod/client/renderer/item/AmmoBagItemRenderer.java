package ru.liko.pjmbasemod.client.renderer.item;

import ru.liko.pjmbasemod.common.item.AmmoBagItem;
import software.bernie.geckolib.renderer.GeoItemRenderer;

public final class AmmoBagItemRenderer extends GeoItemRenderer<AmmoBagItem> {
    public AmmoBagItemRenderer() {
        super(new AmmoBagItemModel());
    }
}
